package cafe.woden.ircclient.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.BackendAvailabilityReasonFormatter;
import cafe.woden.ircclient.app.api.TrayNotificationsPort;
import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.app.core.ConnectionCoordinator;
import cafe.woden.ircclient.app.core.ConnectionCoordinator.ConnectivityChange;
import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.config.IrcPropertiesTestFixtures;
import cafe.woden.ircclient.config.api.ConnectionRuntimeConfigPort;
import cafe.woden.ircclient.config.properties.LogProperties;
import cafe.woden.ircclient.config.servers.ServerCatalog;
import cafe.woden.ircclient.config.servers.ServerRegistry;
import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.irc.adapter.IrcConnectionLifecyclePortAdapter;
import cafe.woden.ircclient.irc.backend.IrcBackendRuntimeClientService;
import cafe.woden.ircclient.irc.quassel.control.QuasselCoreControlPort.QuasselCoreNetworkSummary;
import cafe.woden.ircclient.irc.quassel.control.QuasselCoreControlPort.QuasselCoreSetupPrompt;
import cafe.woden.ircclient.irc.quassel.control.QuasselCoreControlPort.QuasselCoreSetupRequest;
import cafe.woden.ircclient.model.TargetRef;
import io.reactivex.rxjava3.core.Completable;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** First-time setup of a Quassel Core, and what opens once it has synced. */
class ConnectionCoordinatorQuasselSetupTest {
  private static final String SERVER = "quassel";
  private static final TargetRef STATUS = new TargetRef(SERVER, "status");
  private static final String SETUP_REQUIRED = "quassel-phase=setup-required";
  private static final String SYNC_READY = "quassel-phase=sync-ready";

  private final IrcBackendRuntimeClientService irc = mock(IrcBackendRuntimeClientService.class);
  private final UiPort ui = mock(UiPort.class);
  private final ServerRegistry serverRegistry = mock(ServerRegistry.class);
  private final ServerCatalog serverCatalog = mock(ServerCatalog.class);
  private final QuasselCoreSetupRequest request =
      new QuasselCoreSetupRequest("admin", "secret", "SQLite", "Database", Map.of(), Map.of());
  private ConnectionCoordinator coordinator;

  @BeforeEach
  void setUp() {
    when(serverRegistry.serverIds()).thenReturn(Set.of(SERVER));
    when(serverRegistry.find(SERVER)).thenReturn(Optional.of(server("tester", "")));
    when(serverCatalog.containsId(SERVER)).thenReturn(true);
    when(irc.connect(SERVER)).thenReturn(Completable.never());
    when(irc.isQuasselCoreSetupPending(SERVER)).thenReturn(true);
    when(irc.quasselCoreSetupPrompt(SERVER)).thenReturn(Optional.empty());
    when(irc.submitQuasselCoreSetup(SERVER, request)).thenReturn(Completable.complete());
    when(irc.quasselCoreNetworks(SERVER)).thenReturn(List.of());
    when(ui.promptQuasselCoreSetup(eq(SERVER), any())).thenReturn(Optional.of(request));
    coordinator =
        new ConnectionCoordinator(
            new IrcConnectionLifecyclePortAdapter(irc),
            irc,
            irc,
            ui,
            serverRegistry,
            serverCatalog,
            mock(ConnectionRuntimeConfigPort.class),
            new LogProperties(false, true, false, true, true, true, 0, 50_000, 250, null),
            mock(TrayNotificationsPort.class),
            null,
            BackendAvailabilityReasonFormatter.builtInsBackendMetadata());
  }

  @Test
  void asksWithAnEmptyFormWhenTheCoreSentNoChoices() {
    update(SETUP_REQUIRED);

    verify(ui)
        .promptQuasselCoreSetup(
            SERVER, new QuasselCoreSetupPrompt(SERVER, "", List.of(), List.of(), Map.of()));
  }

  @Test
  void staysOfflineWhenTheDialogIsClosed() {
    when(ui.promptQuasselCoreSetup(eq(SERVER), any())).thenReturn(Optional.empty());

    update(SETUP_REQUIRED);

    verify(irc, never()).submitQuasselCoreSetup(anyString(), any());
    verify(irc, never()).connect(SERVER);
    verify(serverRegistry, never()).upsert(any());
  }

  @Test
  void doesNotAskWhenSetupIsNoLongerNeeded() {
    when(irc.isQuasselCoreSetupPending(SERVER)).thenReturn(false);

    update(SETUP_REQUIRED);

    verify(ui, never()).promptQuasselCoreSetup(anyString(), any());
  }

  @Test
  void reportsAFailedSetupWithoutReconnecting() {
    when(irc.submitQuasselCoreSetup(SERVER, request))
        .thenReturn(Completable.error(new IllegalStateException("refused")));

    update(SETUP_REQUIRED);

    verify(ui).appendError(eq(STATUS), eq("(qsetup-error)"), contains("refused"));
    verify(irc, never()).connect(SERVER);
    verify(serverRegistry, never()).upsert(any());
  }

  @Test
  void doesNotSaveALoginThatIsAlreadySaved() {
    when(serverRegistry.find(SERVER)).thenReturn(Optional.of(server("admin", "secret")));

    update(SETUP_REQUIRED);

    verify(serverRegistry, never()).upsert(any());
    verify(irc).connect(SERVER);
  }

  @Test
  void asksOnceForARepeatedUpdate() {
    assertEquals(ConnectivityChange.CHANGED, update(SETUP_REQUIRED));
    assertEquals(ConnectivityChange.NONE, update(SETUP_REQUIRED));

    verify(ui, times(1)).promptQuasselCoreSetup(eq(SERVER), any());
  }

  @Test
  void ignoresUnknownUpdates() {
    assertEquals(ConnectivityChange.NONE, update("quassel-phase=something-new"));
    assertEquals(ConnectivityChange.NONE, update("other"));
  }

  @Test
  void opensTheNetworkManagerAfterSetupEvenWhenNetworksCannotBeRead() {
    when(irc.quasselCoreNetworks(SERVER)).thenThrow(new IllegalStateException("not ready"));

    update(SETUP_REQUIRED);
    update(SYNC_READY);

    verify(ui, timeout(5_000)).openQuasselNetworkManager(SERVER);
  }

  @Test
  void asksForAFirstNetworkOnlyWhenThereIsNone() {
    when(irc.quasselCoreNetworks(SERVER))
        .thenReturn(
            List.of(
                new QuasselCoreNetworkSummary(
                    2, "libera", true, true, 1, "irc.libera.chat", 6697, true, Map.of())));

    update(SETUP_REQUIRED);
    update(SYNC_READY);

    verify(ui, timeout(5_000)).openQuasselNetworkManager(SERVER);
    verify(ui)
        .appendStatus(
            STATUS, "(qsetup)", "Quassel setup complete. Opening Quassel Network Manager…");
  }

  @Test
  void opensTheQueuedNetworkManagerOnce() throws Exception {
    coordinator.queueOpenQuasselNetworkManagerOnSyncReady(SERVER);

    update(SYNC_READY);
    update("quassel-phase=authenticating");
    update(SYNC_READY);

    SwingUtilities.invokeAndWait(() -> {});
    verify(ui, times(1)).openQuasselNetworkManager(SERVER);
  }

  @Test
  void forgetsTheQueuedNetworkManagerWhenTheServerIsRemoved() throws Exception {
    coordinator.queueOpenQuasselNetworkManagerOnSyncReady(SERVER);
    coordinator.markQuasselSetupSubmitted(SERVER);
    coordinator.onServersUpdated(List.of(), null);
    coordinator.onServersUpdated(List.of(server("tester", "")), null);

    update(SYNC_READY);

    verify(ui, timeout(5_000)).syncQuasselNetworks(SERVER, List.of());
    SwingUtilities.invokeAndWait(() -> {});
    verify(ui, never()).openQuasselNetworkManager(SERVER);
  }

  private ConnectivityChange update(String source) {
    return coordinator.handleConnectivityEvent(
        SERVER, new IrcEvent.ConnectionFeaturesUpdated(Instant.now(), source), null);
  }

  private static IrcProperties.Server server(String login, String password) {
    return IrcPropertiesTestFixtures.serverBuilder(SERVER)
        .login(login)
        .serverPassword(password)
        .backend(IrcProperties.Server.Backend.QUASSEL_CORE)
        .build();
  }
}

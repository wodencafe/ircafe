package cafe.woden.ircclient.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.BackendAvailabilityReasonFormatter;
import cafe.woden.ircclient.app.api.ConnectionState;
import cafe.woden.ircclient.app.api.TrayNotificationsPort;
import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.app.core.ConnectionCoordinator;
import cafe.woden.ircclient.config.api.ConnectionRuntimeConfigPort;
import cafe.woden.ircclient.config.properties.LogProperties;
import cafe.woden.ircclient.config.servers.ServerCatalog;
import cafe.woden.ircclient.config.servers.ServerRegistry;
import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.irc.adapter.IrcConnectionLifecyclePortAdapter;
import cafe.woden.ircclient.irc.backend.IrcBackendRuntimeClientService;
import io.reactivex.rxjava3.core.Completable;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** What the status bar, the connect buttons and the server details show. */
class ConnectionCoordinatorStatusTest {
  private final IrcBackendRuntimeClientService irc = mock(IrcBackendRuntimeClientService.class);
  private final UiPort ui = mock(UiPort.class);
  private ConnectionCoordinator coordinator;

  @Test
  void saysWhenThereAreNoServers() {
    open();

    assertStatus("No servers configured");
    verify(ui).setConnectionControlsEnabled(false, false);
  }

  @Test
  void followsASingleServer() {
    open("libera");
    assertStatus("Disconnected");

    coordinator.connectOne("libera");
    assertStatus("Connecting…");
    connected("libera");
    assertStatus("Connected");
    reconnecting("libera", "Ping timeout");
    assertStatus("Reconnecting…");
    coordinator.disconnectOne("libera");
    assertStatus("Disconnecting…");
    disconnected("libera");
    assertStatus("Disconnected");
  }

  @Test
  void countsSeveralServers() {
    open("libera", "oftc", "efnet");

    coordinator.connectOne("libera");
    coordinator.connectOne("oftc");
    assertStatus("Connecting (2/3)…");
    connected("libera");
    assertStatus("Connected (1/3), connecting…");
    reconnecting("oftc", "Ping timeout");
    assertStatus("Connected (1/3), reconnecting…");
    reconnecting("libera", "Ping timeout");
    assertStatus("Reconnecting (2/3)…");
    coordinator.disconnectOne("oftc");
    assertStatus("Disconnecting (1/3)…");
  }

  @Test
  void countsServersThatNeedQuasselSetup() {
    open("one", "two");

    setupRequired("one");
    assertStatus("Disconnected (Quassel setup required)");
    setupRequired("two");
    assertStatus("Disconnected (Quassel setup required: 2)");
  }

  @Test
  void enablesTheButtonsThatCanDoSomething() {
    open("libera", "oftc");
    verify(ui).setConnectionControlsEnabled(true, false);

    coordinator.connectOne("libera");
    verify(ui, atLeastOnce()).setConnectionControlsEnabled(true, true);
    coordinator.connectOne("oftc");
    verify(ui, atLeastOnce()).setConnectionControlsEnabled(false, true);
  }

  @Test
  void countsConnectedServers() {
    open("libera", "oftc");
    connected("libera");
    coordinator.connectOne("oftc");

    assertTrue(coordinator.isConnected("libera"));
    assertFalse(coordinator.isConnected("oftc"));
    assertEquals(1, coordinator.connectedCount());
    assertEquals(Set.of("libera"), coordinator.connectedServerIdsSnapshot());
  }

  @Test
  void showsTheLastErrorAndRetryTimeUntilConnected() {
    open("libera");

    reconnecting("libera", "Ping timeout");
    verify(ui).setServerConnectionDiagnostics(eq("libera"), eq("Ping timeout"), anyLong());

    connected("libera");
    verify(ui).setServerConnectionDiagnostics("libera", "", null);
  }

  @Test
  void showsAnErrorOnce() {
    open("libera");

    coordinator.noteConnectionError("libera", " Bad password ");
    coordinator.noteConnectionError("libera", "Bad password");
    verify(ui, times(1)).setServerConnectionDiagnostics("libera", "Bad password", null);

    coordinator.noteConnectionError("libera", " ");
    coordinator.noteConnectionError("libera", "");
    verify(ui, times(1)).setServerConnectionDiagnostics("libera", "", null);

    clearInvocations(ui);
    coordinator.noteConnectionError(" ", "ignored");
    verify(ui, never()).setServerConnectionDiagnostics(anyString(), anyString(), any());
  }

  @Test
  void forgetsTheStatusOfARemovedServer() {
    open("libera");
    connected("libera");
    coordinator.noteConnectionError("libera", "Bad password");
    clearInvocations(ui);

    coordinator.onServersUpdated(List.of(), null);

    assertFalse(coordinator.isConnected("libera"));
    verify(ui).setServerConnectionState("libera", ConnectionState.DISCONNECTED);
    verify(ui).setServerDesiredOnline("libera", false);
    verify(ui).setServerConnectionDiagnostics("libera", "", null);
  }

  private void open(String... servers) {
    ServerRegistry serverRegistry = mock(ServerRegistry.class);
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    when(serverRegistry.serverIds()).thenReturn(Set.of(servers));
    when(serverCatalog.containsId(anyString())).thenReturn(true);
    when(irc.connect(anyString())).thenReturn(Completable.never());
    when(irc.disconnect(anyString(), any())).thenReturn(Completable.never());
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

  private void connected(String server) {
    event(server, new IrcEvent.Connected(Instant.now(), "irc.example.net", 6697, "tester"));
  }

  private void reconnecting(String server, String reason) {
    event(server, new IrcEvent.Reconnecting(Instant.now(), 1, 5_000L, reason));
  }

  private void disconnected(String server) {
    event(server, new IrcEvent.Disconnected(Instant.now(), "gone"));
  }

  private void setupRequired(String server) {
    event(
        server,
        new IrcEvent.ConnectionFeaturesUpdated(Instant.now(), "quassel-phase=setup-required"));
  }

  private void event(String server, IrcEvent event) {
    coordinator.handleConnectivityEvent(server, event, null);
  }

  private void assertStatus(String expected) {
    ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
    verify(ui, atLeastOnce()).setConnectionStatusText(text.capture());
    assertEquals(expected, text.getValue());
  }
}

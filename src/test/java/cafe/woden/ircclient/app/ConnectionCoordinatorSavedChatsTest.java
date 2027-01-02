package cafe.woden.ircclient.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.BackendAvailabilityReasonFormatter;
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
import cafe.woden.ircclient.model.TargetRef;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Channels and private chats that come back from the last session. */
class ConnectionCoordinatorSavedChatsTest {
  private static final String SERVER = "libera";

  private final IrcBackendRuntimeClientService irc = mock(IrcBackendRuntimeClientService.class);
  private final UiPort ui = mock(UiPort.class);
  private final ServerRegistry serverRegistry = mock(ServerRegistry.class);
  private final ServerCatalog serverCatalog = mock(ServerCatalog.class);
  private final ConnectionRuntimeConfigPort runtimeConfig = mock(ConnectionRuntimeConfigPort.class);

  @BeforeEach
  void setUp() {
    when(serverRegistry.serverIds()).thenReturn(Set.of(SERVER));
    when(serverCatalog.containsId(SERVER)).thenReturn(true);
  }

  @Test
  void restoresEveryChatOfALongList() {
    List<String> nicks = names("nick", 120);
    List<String> channels = names("#channel", 120);
    ConnectionCoordinator coordinator = coordinator(true);
    when(runtimeConfig.readPrivateMessageTargets(SERVER)).thenReturn(nicks);
    when(runtimeConfig.readKnownChannels(SERVER)).thenReturn(channels);

    connect(coordinator);

    for (String nick : nicks) {
      verify(ui, timeout(5_000)).ensureTargetExists(chat(nick));
    }
    for (String channel : channels) {
      verify(ui, timeout(5_000)).ensureTargetExists(chat(channel));
      verify(ui, timeout(5_000)).setChannelDisconnected(chat(channel), true);
    }
  }

  @Test
  void restoresEachChatOnceAndSkipsBlankNames() throws Exception {
    ConnectionCoordinator coordinator = coordinator(true);
    when(runtimeConfig.readPrivateMessageTargets(SERVER))
        .thenReturn(List.of(" Alice ", "alice", " ", "title"));
    when(runtimeConfig.readKnownChannels(SERVER))
        .thenReturn(List.of("#java", "#JAVA", "", "not-a-channel", "#last"));

    connect(coordinator);

    verify(ui, timeout(5_000)).setChannelDisconnected(chat("#last"), true);
    settleEdt();
    verify(ui).ensureTargetExists(chat("Alice"));
    verify(ui).ensureTargetExists(chat("#java"));
    verify(ui, never()).ensureTargetExists(chat("title"));
    verify(ui, never()).ensureTargetExists(chat("not-a-channel"));
  }

  @Test
  void leavesPrivateChatsOutWhenTheyAreNotSaved() throws Exception {
    ConnectionCoordinator coordinator = coordinator(false);
    when(runtimeConfig.readKnownChannels(SERVER)).thenReturn(List.of("#java"));

    connect(coordinator);

    verify(ui, timeout(5_000)).setChannelDisconnected(chat("#java"), true);
    settleEdt();
    verify(runtimeConfig, never()).readPrivateMessageTargets(SERVER);
  }

  @Test
  void doesNotMarkAChannelDisconnectedAfterJoiningIt() throws Exception {
    ConnectionCoordinator coordinator = coordinator(true);
    when(runtimeConfig.readKnownChannels(SERVER)).thenReturn(List.of("#java", "#parted", "#last"));
    coordinator.noteJoinedChannel(SERVER, "#Java");
    coordinator.noteJoinedChannel(SERVER, "#parted");
    coordinator.clearJoinedChannelObservation(SERVER, "#PARTED");

    connect(coordinator);

    verify(ui, timeout(5_000)).setChannelDisconnected(chat("#last"), true);
    settleEdt();
    verify(ui, never()).setChannelDisconnected(chat("#java"), true);
    verify(ui).setChannelDisconnected(chat("#parted"), true);
  }

  @Test
  void marksJoinedChannelsDisconnectedWhenTheConnectionEnds() {
    when(runtimeConfig.readKnownChannels(SERVER)).thenReturn(List.of("#java"));
    ConnectionCoordinator coordinator = coordinator(true);
    coordinator.noteJoinedChannel(SERVER, "#java");
    clearInvocations(ui);

    disconnect(coordinator);

    verify(ui).ensureTargetExists(chat("#java"));
    verify(ui).setChannelDisconnected(chat("#java"), true);
  }

  @Test
  void doesNotBringBackChannelsWhenARemovedServerDisconnects() {
    when(runtimeConfig.readKnownChannels(SERVER)).thenReturn(List.of("#java"));
    ConnectionCoordinator coordinator = coordinator(true);
    clearInvocations(ui);
    when(serverCatalog.containsId(SERVER)).thenReturn(false);

    disconnect(coordinator);

    verify(ui, never()).ensureTargetExists(chat("#java"));
    verify(ui, never()).setChannelDisconnected(any(), anyBoolean());
  }

  @Test
  void stopsRestoringPrivateChatsWhenTheConnectionEnds() throws Exception {
    List<String> nicks = names("nick", 120);
    ConnectionCoordinator coordinator = coordinator(true);
    when(runtimeConfig.readPrivateMessageTargets(SERVER)).thenReturn(nicks);
    List<TargetRef> restored = new ArrayList<>();
    doAnswer(
            call -> {
              TargetRef target = call.getArgument(0);
              if (!target.isStatus()) restored.add(target);
              if (target.equals(chat("nick0"))) disconnect(coordinator);
              return null;
            })
        .when(ui)
        .ensureTargetExists(any());

    connect(coordinator);

    verify(ui, timeout(5_000)).ensureTargetExists(chat("nick0"));
    settleEdt();
    SwingUtilities.invokeAndWait(() -> assertEquals(48, restored.size()));
  }

  @Test
  void keepsGoingWhenAChatCannotBeShown() {
    ConnectionCoordinator coordinator = coordinator(true);
    when(runtimeConfig.readPrivateMessageTargets(SERVER)).thenReturn(List.of("Broken", "Alice"));
    when(runtimeConfig.readKnownChannels(SERVER)).thenReturn(List.of("#java"));
    doAnswer(
            call -> {
              throw new IllegalStateException("cannot show");
            })
        .when(ui)
        .ensureTargetExists(chat("Broken"));

    connect(coordinator);

    verify(ui, timeout(5_000)).ensureTargetExists(chat("Alice"));
    verify(ui, timeout(5_000)).setChannelDisconnected(chat("#java"), true);
  }

  @Test
  void restoresChannelsWhenPrivateChatsCannotBeRead() {
    ConnectionCoordinator coordinator = coordinator(true);
    when(runtimeConfig.readPrivateMessageTargets(SERVER)).thenThrow(new IllegalStateException());
    when(runtimeConfig.readKnownChannels(SERVER)).thenReturn(List.of("#java"));

    connect(coordinator);

    verify(ui, timeout(5_000)).setChannelDisconnected(chat("#java"), true);
  }

  @Test
  void restoresNothingForAServerThatIsGone() throws Exception {
    ConnectionCoordinator coordinator = coordinator(true);
    when(serverCatalog.containsId(SERVER)).thenReturn(false);
    when(runtimeConfig.readKnownChannels(SERVER)).thenReturn(List.of("#java"));

    connect(coordinator);

    verify(runtimeConfig, timeout(5_000).atLeast(2)).readKnownChannels(SERVER);
    settleEdt();
    verify(ui, never()).setChannelDisconnected(any(), anyBoolean());
  }

  private ConnectionCoordinator coordinator(boolean savePrivateChats) {
    return new ConnectionCoordinator(
        new IrcConnectionLifecyclePortAdapter(irc),
        irc,
        irc,
        ui,
        serverRegistry,
        serverCatalog,
        runtimeConfig,
        new LogProperties(false, true, false, true, savePrivateChats, true, 0, 50_000, 250, null),
        mock(TrayNotificationsPort.class),
        null,
        BackendAvailabilityReasonFormatter.builtInsBackendMetadata());
  }

  private static void connect(ConnectionCoordinator coordinator) {
    coordinator.handleConnectivityEvent(
        SERVER, new IrcEvent.Connected(Instant.now(), "irc.example.net", 6697, "tester"), null);
  }

  private static void disconnect(ConnectionCoordinator coordinator) {
    coordinator.handleConnectivityEvent(
        SERVER, new IrcEvent.Disconnected(Instant.now(), "gone"), null);
  }

  /** Each long list takes one Swing event per group of chats. */
  private static void settleEdt() throws Exception {
    for (int i = 0; i < 10; i++) {
      SwingUtilities.invokeAndWait(() -> {});
    }
  }

  private static TargetRef chat(String name) {
    return new TargetRef(SERVER, name);
  }

  private static List<String> names(String prefix, int count) {
    return IntStream.range(0, count).mapToObj(i -> prefix + i).toList();
  }
}

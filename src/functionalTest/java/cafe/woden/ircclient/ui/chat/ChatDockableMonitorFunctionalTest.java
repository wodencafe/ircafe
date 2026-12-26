package cafe.woden.ircclient.ui.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.ChannelMetadataPort;
import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.config.IrcPropertiesTestFixtures;
import cafe.woden.ircclient.config.RuntimeConfigStoreTestFixtures;
import cafe.woden.ircclient.config.adapter.RuntimeConfigDiagnosticsAdapter;
import cafe.woden.ircclient.config.adapter.RuntimeConfigMonitorRosterAdapter;
import cafe.woden.ircclient.config.runtime.RuntimeConfigStore;
import cafe.woden.ircclient.dcc.internal.DccTransferStore;
import cafe.woden.ircclient.diagnostics.internal.ApplicationDiagnosticsService;
import cafe.woden.ircclient.diagnostics.internal.JfrRuntimeEventsService;
import cafe.woden.ircclient.diagnostics.internal.SpringRuntimeEventsService;
import cafe.woden.ircclient.ignore.internal.IgnoreListService;
import cafe.woden.ircclient.ignore.internal.IgnoreStatusService;
import cafe.woden.ircclient.interceptors.internal.InterceptorStore;
import cafe.woden.ircclient.irc.client.IrcClientService;
import cafe.woden.ircclient.irc.roster.UserListStore;
import cafe.woden.ircclient.logging.history.ChatHistoryService;
import cafe.woden.ircclient.logging.viewer.ChatLogViewerService;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.monitor.internal.MonitorListService;
import cafe.woden.ircclient.net.internal.ServerProxyResolver;
import cafe.woden.ircclient.notifications.internal.NotificationStore;
import cafe.woden.ircclient.state.api.ModeRoutingPort;
import cafe.woden.ircclient.state.api.ServerIsupportStatePort;
import cafe.woden.ircclient.testutil.FunctionalTestWiringSupport;
import cafe.woden.ircclient.ui.backend.BackendUiProfileProvider;
import cafe.woden.ircclient.ui.bus.ActiveInputRouter;
import cafe.woden.ircclient.ui.bus.OutboundLineBus;
import cafe.woden.ircclient.ui.bus.TargetActivationBus;
import cafe.woden.ircclient.ui.chat.transcript.ChatTranscriptStore;
import cafe.woden.ircclient.ui.coordinator.MessageActionCapabilityPolicy;
import cafe.woden.ircclient.ui.ignore.IgnoreListDialog;
import cafe.woden.ircclient.ui.input.CommandHistoryStore;
import cafe.woden.ircclient.ui.monitor.MonitorPanel;
import cafe.woden.ircclient.ui.servertree.ServerTreeDockable;
import cafe.woden.ircclient.ui.settings.UiSettingsBus;
import cafe.woden.ircclient.ui.settings.spellcheck.SpellcheckSettingsBus;
import cafe.woden.ircclient.ui.terminal.ConsoleTeeService;
import cafe.woden.ircclient.ui.terminal.TerminalDockable;
import cafe.woden.ircclient.ui.userlist.NickContextMenuFactory;
import cafe.woden.ircclient.ui.userlist.UserListDockable;
import cafe.woden.ircclient.util.VirtualThreads;
import io.reactivex.rxjava3.core.Flowable;
import java.awt.Component;
import java.awt.Container;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.List;
import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ChatDockableMonitorFunctionalTest {

  @TempDir Path tempDir;

  @Test
  void monitorPanelReflectsRosterUpdatesAndOnlineState() throws Exception {
    Fixture fixture = createFixture();
    try {
      fixture.monitorListService.addNicks("libera", List.of("alice", "bob"));
      onEdt(() -> fixture.chat.setActiveTarget(TargetRef.monitorGroup("libera")));
      flushEdt();

      onEdt(
          () -> {
            assertEquals("Monitor", fixture.chat.getTabText());
            assertEquals("Monitor - libera", fixture.monitorTitle.getText());
            assertEquals(2, fixture.monitorTable.getRowCount());
            assertEquals("Unknown", statusForNick(fixture.monitorTable, "alice"));
            assertEquals("Unknown", statusForNick(fixture.monitorTable, "bob"));
          });

      Thread updater =
          new Thread(
              () -> fixture.monitorListService.addNicks("libera", List.of("carol")),
              "monitor-list-updater");
      updater.start();
      updater.join();
      flushEdt();

      onEdt(
          () -> {
            assertEquals(3, fixture.monitorTable.getRowCount());
            assertEquals("Unknown", statusForNick(fixture.monitorTable, "carol"));
          });

      onEdt(() -> fixture.chat.setPrivateMessageOnlineState("libera", "alice", true));
      flushEdt();

      onEdt(
          () -> {
            assertEquals("Online", statusForNick(fixture.monitorTable, "alice"));
            assertEquals("Unknown", statusForNick(fixture.monitorTable, "bob"));
            assertEquals("Unknown", statusForNick(fixture.monitorTable, "carol"));
          });
    } finally {
      onEdt(fixture.chat::shutdown);
      flushEdt();
    }
  }

  private Fixture createFixture() throws Exception {
    RuntimeConfigStore runtimeConfig =
        RuntimeConfigStoreTestFixtures.storeWithServers(
            tempDir.resolve("ircafe.yml"), server("libera"));
    MonitorListService monitorListService =
        new MonitorListService(new RuntimeConfigMonitorRosterAdapter(runtimeConfig));

    ChatTranscriptStore transcripts = mock(ChatTranscriptStore.class);
    ServerTreeDockable serverTree = mock(ServerTreeDockable.class);
    when(serverTree.managedChannelsChangedByServer()).thenReturn(Flowable.never());
    when(serverTree.openChannelsForServer(anyString())).thenReturn(List.of());
    when(serverTree.managedChannelsForServer(anyString())).thenReturn(List.of());
    NotificationStore notificationStore = new NotificationStore();
    TargetActivationBus activationBus = new TargetActivationBus();
    OutboundLineBus outboundBus = new OutboundLineBus();
    IrcClientService irc = mock(IrcClientService.class);
    BackendUiProfileProvider backendUiProfileProvider = mock(BackendUiProfileProvider.class);
    MessageActionCapabilityPolicy messageActionCapabilityPolicy =
        mock(MessageActionCapabilityPolicy.class);
    ModeRoutingPort modeRoutingState = mock(ModeRoutingPort.class);
    ServerIsupportStatePort serverIsupportState =
        FunctionalTestWiringSupport.fallbackIsupportState();
    ActiveInputRouter activeInputRouter = new ActiveInputRouter();
    IgnoreListService ignoreListService = mock(IgnoreListService.class);
    IgnoreStatusService ignoreStatusService = mock(IgnoreStatusService.class);
    IgnoreListDialog ignoreListDialog = mock(IgnoreListDialog.class);
    UserListStore userListStore = mock(UserListStore.class);
    UserListDockable usersDock = mock(UserListDockable.class);
    NickContextMenuFactory nickContextMenuFactory = new NickContextMenuFactory();
    ServerProxyResolver proxyResolver = mock(ServerProxyResolver.class);
    ChatHistoryService chatHistoryService = mock(ChatHistoryService.class);
    ChannelMetadataPort channelMetadataStore = mock(ChannelMetadataPort.class);
    ChatLogViewerService chatLogViewerService = mock(ChatLogViewerService.class);
    InterceptorStore interceptorStore = mock(InterceptorStore.class);
    when(interceptorStore.changes()).thenReturn(Flowable.never());
    DccTransferStore dccTransferStore = new DccTransferStore();
    TerminalDockable terminalDockable = new TerminalDockable(mock(ConsoleTeeService.class));
    ApplicationDiagnosticsService applicationDiagnosticsService =
        mock(ApplicationDiagnosticsService.class);
    JfrRuntimeEventsService jfrRuntimeEventsService =
        new JfrRuntimeEventsService(new RuntimeConfigDiagnosticsAdapter(runtimeConfig));
    SpringRuntimeEventsService springRuntimeEventsService = new SpringRuntimeEventsService();
    UiSettingsBus settingsBus = mock(UiSettingsBus.class);
    when(settingsBus.get()).thenReturn(null);
    SpellcheckSettingsBus spellcheckSettingsBus = mock(SpellcheckSettingsBus.class);
    CommandHistoryStore commandHistoryStore = mock(CommandHistoryStore.class);

    Holder holder = new Holder();
    onEdt(
        () ->
            holder.chat =
                FunctionalTestWiringSupport.newChatDockable(
                    transcripts,
                    serverTree,
                    notificationStore,
                    activationBus,
                    outboundBus,
                    irc,
                    modeRoutingState,
                    serverIsupportState,
                    backendUiProfileProvider,
                    messageActionCapabilityPolicy,
                    activeInputRouter,
                    ignoreListService,
                    ignoreStatusService,
                    ignoreListDialog,
                    monitorListService,
                    userListStore,
                    usersDock,
                    nickContextMenuFactory,
                    proxyResolver,
                    chatHistoryService,
                    channelMetadataStore,
                    chatLogViewerService,
                    interceptorStore,
                    dccTransferStore,
                    terminalDockable,
                    applicationDiagnosticsService,
                    jfrRuntimeEventsService,
                    springRuntimeEventsService,
                    settingsBus,
                    spellcheckSettingsBus,
                    commandHistoryStore,
                    VirtualThreads.newSingleThreadExecutor("test-chat-monitor-log-viewer"),
                    VirtualThreads.newSingleThreadExecutor("test-chat-monitor-interceptor")));

    ChatDockable chat = holder.chat;
    MonitorPanel monitorPanel = findFirst(chat, MonitorPanel.class);
    assertNotNull(monitorPanel);
    JLabel title = findByName(monitorPanel, JLabel.class, "monitor.title");
    JTable table = findByName(monitorPanel, JTable.class, "monitor.table");
    assertNotNull(title);
    assertNotNull(table);
    return new Fixture(chat, monitorListService, title, table);
  }

  private static String statusForNick(JTable table, String nick) {
    String needle = (nick == null) ? "" : nick.trim();
    if (needle.isEmpty()) return "";
    int rows = table.getRowCount();
    for (int row = 0; row < rows; row++) {
      Object nickCell = table.getValueAt(row, 1);
      if (needle.equalsIgnoreCase(String.valueOf(nickCell))) {
        return String.valueOf(table.getValueAt(row, 0));
      }
    }
    return "";
  }

  private static <T extends Component> T findFirst(Component root, Class<T> type) {
    if (root == null || type == null) return null;
    if (type.isInstance(root)) return type.cast(root);
    if (!(root instanceof Container container)) return null;
    for (Component child : container.getComponents()) {
      T found = findFirst(child, type);
      if (found != null) return found;
    }
    return null;
  }

  private static <T extends Component> T findByName(Component root, Class<T> type, String name) {
    if (root == null || type == null || name == null) return null;
    if (type.isInstance(root) && name.equals(root.getName())) {
      return type.cast(root);
    }
    if (!(root instanceof Container container)) return null;
    for (Component child : container.getComponents()) {
      T found = findByName(child, type, name);
      if (found != null) return found;
    }
    return null;
  }

  private static IrcProperties.Server server(String id) {
    return IrcPropertiesTestFixtures.server(id);
  }

  private static void onEdt(ThrowingRunnable runnable)
      throws InvocationTargetException, InterruptedException {
    if (SwingUtilities.isEventDispatchThread()) {
      try {
        runnable.run();
      } catch (Exception e) {
        throw new RuntimeException(e);
      }
      return;
    }
    SwingUtilities.invokeAndWait(
        () -> {
          try {
            runnable.run();
          } catch (Exception e) {
            throw new RuntimeException(e);
          }
        });
  }

  private static void flushEdt() throws InvocationTargetException, InterruptedException {
    if (SwingUtilities.isEventDispatchThread()) return;
    SwingUtilities.invokeAndWait(() -> {});
  }

  @FunctionalInterface
  private interface ThrowingRunnable {
    void run() throws Exception;
  }

  private static final class Holder {
    private ChatDockable chat;
  }

  private record Fixture(
      ChatDockable chat,
      MonitorListService monitorListService,
      JLabel monitorTitle,
      JTable monitorTable) {}
}

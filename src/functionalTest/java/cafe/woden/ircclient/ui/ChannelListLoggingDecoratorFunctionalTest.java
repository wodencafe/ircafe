package cafe.woden.ircclient.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.ChannelMetadataPort;
import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.config.IrcPropertiesTestFixtures;
import cafe.woden.ircclient.config.RuntimeConfigStoreTestFixtures;
import cafe.woden.ircclient.config.adapter.RuntimeConfigDiagnosticsAdapter;
import cafe.woden.ircclient.config.adapter.RuntimeConfigMonitorRosterAdapter;
import cafe.woden.ircclient.config.adapter.RuntimeConfigServerTreeAdapter;
import cafe.woden.ircclient.config.properties.LogProperties;
import cafe.woden.ircclient.config.runtime.RuntimeConfigStore;
import cafe.woden.ircclient.config.servers.EphemeralServerRegistry;
import cafe.woden.ircclient.config.servers.ServerCatalog;
import cafe.woden.ircclient.config.servers.ServerRegistry;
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
import cafe.woden.ircclient.logging.internal.LogLineFactory;
import cafe.woden.ircclient.logging.viewer.ChatLogViewerService;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.monitor.internal.MonitorListService;
import cafe.woden.ircclient.net.internal.ServerProxyResolver;
import cafe.woden.ircclient.notifications.internal.NotificationStore;
import cafe.woden.ircclient.state.api.ModeRoutingPort;
import cafe.woden.ircclient.state.api.ServerIsupportStatePort;
import cafe.woden.ircclient.testutil.FunctionalTestWiringSupport;
import cafe.woden.ircclient.ui.adapter.SwingUiPort;
import cafe.woden.ircclient.ui.backend.BackendUiContext;
import cafe.woden.ircclient.ui.backend.BackendUiProfile;
import cafe.woden.ircclient.ui.backend.BackendUiProfileProvider;
import cafe.woden.ircclient.ui.bus.ActiveInputRouter;
import cafe.woden.ircclient.ui.bus.OutboundLineBus;
import cafe.woden.ircclient.ui.bus.TargetActivationBus;
import cafe.woden.ircclient.ui.channellist.ChannelListPanel;
import cafe.woden.ircclient.ui.chat.ChatDockManager;
import cafe.woden.ircclient.ui.chat.ChatDockable;
import cafe.woden.ircclient.ui.chat.MentionPatternRegistry;
import cafe.woden.ircclient.ui.chat.transcript.ChatTranscriptStore;
import cafe.woden.ircclient.ui.controls.ConnectButton;
import cafe.woden.ircclient.ui.controls.DisconnectButton;
import cafe.woden.ircclient.ui.coordinator.MessageActionCapabilityPolicy;
import cafe.woden.ircclient.ui.ignore.IgnoreListDialog;
import cafe.woden.ircclient.ui.input.CommandHistoryStore;
import cafe.woden.ircclient.ui.servertree.ServerTreeDockable;
import cafe.woden.ircclient.ui.settings.UiSettingsBus;
import cafe.woden.ircclient.ui.settings.spellcheck.SpellcheckSettingsBus;
import cafe.woden.ircclient.ui.shell.StatusBar;
import cafe.woden.ircclient.ui.terminal.ConsoleTeeService;
import cafe.woden.ircclient.ui.terminal.TerminalDockable;
import cafe.woden.ircclient.ui.userlist.NickContextMenuFactory;
import cafe.woden.ircclient.ui.userlist.UserListDockable;
import cafe.woden.ircclient.util.VirtualThreads;
import io.reactivex.rxjava3.core.Flowable;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.function.Predicate;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

class ChannelListLoggingDecoratorFunctionalTest {

  @TempDir Path tempDir;

  @Test
  void loggingDecoratorChannelListCallsPopulateTableAndResetsBusyUiState() throws Exception {
    Fixture fixture = createFixture();
    try {
      onEdt(() -> fixture.chat.setActiveTarget(TargetRef.channelList("libera")));
      flushEdt();

      fixture.ui.beginChannelList("libera", "Loading ALIS search results...");
      waitFor(() -> onEdtCall(() -> !fixture.runAlisButton.isEnabled()), Duration.ofSeconds(2));
      waitFor(
          () -> onEdtCall(() -> fixture.listTable.getCursor().getType() == Cursor.WAIT_CURSOR),
          Duration.ofSeconds(2));
      waitFor(
          () -> onEdtCall(() -> fixture.runAlisButton.getIcon() != fixture.defaultAlisIcon),
          Duration.ofSeconds(2));

      fixture.ui.appendChannelListEntry("libera", "#ircafe", 42, "IRCafe test channel");
      waitFor(() -> onEdtCall(() -> fixture.listTable.getRowCount() == 1), Duration.ofSeconds(2));

      fixture.ui.endChannelList("libera", "End of output.");
      waitFor(() -> onEdtCall(() -> fixture.runAlisButton.isEnabled()), Duration.ofSeconds(2));
      waitFor(
          () -> onEdtCall(() -> fixture.listTable.getCursor().getType() == Cursor.DEFAULT_CURSOR),
          Duration.ofSeconds(2));
      waitFor(
          () -> onEdtCall(() -> fixture.runAlisButton.getIcon() == fixture.defaultAlisIcon),
          Duration.ofSeconds(3));

      onEdt(
          () -> {
            assertEquals(1, fixture.listTable.getRowCount());
            assertEquals("#ircafe", String.valueOf(fixture.listTable.getValueAt(0, 0)));
            assertEquals(42, Integer.parseInt(String.valueOf(fixture.listTable.getValueAt(0, 1))));
          });
    } finally {
      fixture.shutdown();
    }
  }

  private Fixture createFixture() throws Exception {
    IrcProperties props = IrcPropertiesTestFixtures.properties(server("libera"));
    RuntimeConfigStore runtimeConfig =
        RuntimeConfigStoreTestFixtures.store(tempDir.resolve("ircafe.yml"), props);
    ServerRegistry serverRegistry =
        new ServerRegistry(props, RuntimeConfigStoreTestFixtures.serverRegistryPort(runtimeConfig));
    ServerCatalog serverCatalog = new ServerCatalog(serverRegistry, new EphemeralServerRegistry());
    LogProperties logProps =
        new LogProperties(true, true, false, true, true, true, 0, null, null, null);

    NotificationStore notificationStore = new NotificationStore();
    InterceptorStore interceptorStore = mock(InterceptorStore.class);
    when(interceptorStore.changes()).thenReturn(Flowable.never());

    ServerTreeDockable serverTree =
        onEdtCall(
            () ->
                FunctionalTestWiringSupport.newServerTreeDockable(
                    serverCatalog,
                    new RuntimeConfigServerTreeAdapter(runtimeConfig),
                    logProps,
                    null,
                    null,
                    new ConnectButton(),
                    new DisconnectButton(),
                    notificationStore,
                    interceptorStore,
                    null,
                    null));

    ChatTranscriptStore transcripts = mock(ChatTranscriptStore.class);
    TargetActivationBus activationBus = new TargetActivationBus();
    OutboundLineBus outboundBus = new OutboundLineBus();
    IrcClientService irc = mock(IrcClientService.class);
    BackendUiProfileProvider backendUiProfileProvider = mock(BackendUiProfileProvider.class);
    when(backendUiProfileProvider.backendUiContext()).thenReturn(BackendUiContext.ircOnly());
    when(backendUiProfileProvider.profileForServer(anyString()))
        .thenAnswer(
            invocation -> BackendUiProfile.ircOnly(invocation.getArgument(0, String.class)));
    MessageActionCapabilityPolicy messageActionCapabilityPolicy =
        mock(MessageActionCapabilityPolicy.class);
    ModeRoutingPort modeRoutingState = mock(ModeRoutingPort.class);
    ServerIsupportStatePort serverIsupportState =
        FunctionalTestWiringSupport.fallbackIsupportState();
    ActiveInputRouter activeInputRouter = new ActiveInputRouter();
    IgnoreListService ignoreListService = mock(IgnoreListService.class);
    IgnoreStatusService ignoreStatusService = mock(IgnoreStatusService.class);
    IgnoreListDialog ignoreListDialog = mock(IgnoreListDialog.class);
    MonitorListService monitorListService =
        new MonitorListService(new RuntimeConfigMonitorRosterAdapter(runtimeConfig));
    UserListStore userListStore = mock(UserListStore.class);
    when(userListStore.get(anyString(), anyString())).thenReturn(List.of());
    NickContextMenuFactory nickContextMenuFactory = new NickContextMenuFactory();
    ServerProxyResolver proxyResolver = mock(ServerProxyResolver.class);
    ChatHistoryService chatHistoryService = mock(ChatHistoryService.class);
    ChannelMetadataPort channelMetadataStore = mock(ChannelMetadataPort.class);
    ChatLogViewerService chatLogViewerService = mock(ChatLogViewerService.class);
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
                    mock(UserListDockable.class),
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
                    VirtualThreads.newSingleThreadExecutor("test-channel-list-log-viewer"),
                    VirtualThreads.newSingleThreadExecutor("test-channel-list-interceptor")));
    ChatDockable chat = holder.chat;

    SwingUiPort swingUiPort =
        new SwingUiPort(
            serverTree,
            chat,
            transcripts,
            mock(MentionPatternRegistry.class),
            notificationStore,
            mock(UserListDockable.class),
            mock(StatusBar.class),
            mock(ConnectButton.class),
            mock(DisconnectButton.class),
            activationBus,
            outboundBus,
            mock(ChatDockManager.class),
            activeInputRouter);
    UiPort loggingUiPort =
        FunctionalTestWiringSupport.newLoggingUiPort(
            swingUiPort, line -> {}, new LogLineFactory(), logProps);

    ChannelListPanel panel = field(chat, "channelListPanel", ChannelListPanel.class);
    JTable listTable = find(panel, JTable.class, t -> t.getColumnCount() == 3);
    JButton runAlisButton =
        find(
            panel,
            JButton.class,
            b -> "Run ALIS search".equals(b.getAccessibleContext().getAccessibleName()));
    Icon defaultAlisIcon = onEdtCall(runAlisButton::getIcon);
    return new Fixture(serverTree, chat, loggingUiPort, listTable, runAlisButton, defaultAlisIcon);
  }

  private static IrcProperties.Server server(String id) {
    return IrcPropertiesTestFixtures.server(id);
  }

  private static void waitFor(ThrowingBooleanSupplier condition, Duration timeout)
      throws Exception {
    Instant deadline = Instant.now().plus(timeout);
    while (Instant.now().isBefore(deadline)) {
      flushEdt();
      if (condition.getAsBoolean()) return;
      Thread.sleep(25);
    }
    flushEdt();
    assertTrue(condition.getAsBoolean(), "Timed out waiting for condition");
  }

  private static void flushEdt() throws InvocationTargetException, InterruptedException {
    if (SwingUtilities.isEventDispatchThread()) return;
    SwingUtilities.invokeAndWait(() -> {});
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

  private static <T> T onEdtCall(ThrowingSupplier<T> supplier)
      throws InvocationTargetException, InterruptedException {
    if (SwingUtilities.isEventDispatchThread()) {
      try {
        return supplier.get();
      } catch (Exception e) {
        throw new RuntimeException(e);
      }
    }
    final java.util.concurrent.atomic.AtomicReference<T> out =
        new java.util.concurrent.atomic.AtomicReference<>();
    SwingUtilities.invokeAndWait(
        () -> {
          try {
            out.set(supplier.get());
          } catch (Exception e) {
            throw new RuntimeException(e);
          }
        });
    return out.get();
  }

  private static <T extends Component> T find(
      Container parent, Class<T> type, Predicate<T> matches) {
    T found = search(parent, type, matches);
    if (found == null) throw new AssertionError("No matching " + type.getSimpleName());
    return found;
  }

  private static <T extends Component> T search(
      Container parent, Class<T> type, Predicate<T> matches) {
    for (Component child : parent.getComponents()) {
      if (type.isInstance(child) && matches.test(type.cast(child))) return type.cast(child);
      if (child instanceof Container container) {
        T found = search(container, type, matches);
        if (found != null) return found;
      }
    }
    return null;
  }

  private static <T> T field(Object target, String name, Class<T> type) throws Exception {
    Field f = target.getClass().getDeclaredField(name);
    f.setAccessible(true);
    return type.cast(f.get(target));
  }

  @FunctionalInterface
  private interface ThrowingRunnable {
    void run() throws Exception;
  }

  @FunctionalInterface
  private interface ThrowingBooleanSupplier {
    boolean getAsBoolean() throws Exception;
  }

  @FunctionalInterface
  private interface ThrowingSupplier<T> {
    T get() throws Exception;
  }

  private static final class Holder {
    private ChatDockable chat;
  }

  private record Fixture(
      ServerTreeDockable serverTree,
      ChatDockable chat,
      UiPort ui,
      JTable listTable,
      JButton runAlisButton,
      Icon defaultAlisIcon) {
    void shutdown() throws Exception {
      onEdt(
          () -> {
            ReflectionTestUtils.invokeMethod(chat, "shutdown");
            serverTree.shutdown();
          });
      flushEdt();
    }
  }
}

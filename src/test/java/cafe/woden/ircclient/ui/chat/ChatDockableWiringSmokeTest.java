package cafe.woden.ircclient.ui.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.ChannelMetadataPort;
import cafe.woden.ircclient.app.api.Ircv3ReadMarkerFeatureSupport;
import cafe.woden.ircclient.app.api.PrivateMessageRequest;
import cafe.woden.ircclient.app.commands.BackendNamedCommandCatalog;
import cafe.woden.ircclient.app.commands.SlashCommandPresentationCatalog;
import cafe.woden.ircclient.app.translation.MessageTranslationDispatcher;
import cafe.woden.ircclient.app.translation.MessageTranslationSettingsBus;
import cafe.woden.ircclient.config.api.InstalledPluginsPort;
import cafe.woden.ircclient.dcc.internal.DccTransferStore;
import cafe.woden.ircclient.ignore.internal.IgnoreListService;
import cafe.woden.ircclient.ignore.internal.IgnoreStatusService;
import cafe.woden.ircclient.interceptors.internal.InterceptorStore;
import cafe.woden.ircclient.irc.port.IrcMediatorInteractionPort;
import cafe.woden.ircclient.irc.port.IrcTypingPort;
import cafe.woden.ircclient.irc.roster.UserListStore;
import cafe.woden.ircclient.logging.history.ChatHistoryService;
import cafe.woden.ircclient.logging.internal.NoOpChatRedactionAuditService;
import cafe.woden.ircclient.logging.viewer.ChatLogViewerService;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.monitor.internal.MonitorListService;
import cafe.woden.ircclient.net.internal.ServerProxyResolver;
import cafe.woden.ircclient.notifications.internal.NotificationStore;
import cafe.woden.ircclient.state.api.ModeRoutingPort;
import cafe.woden.ircclient.state.api.ServerIsupportStatePort;
import cafe.woden.ircclient.ui.adapter.SwingUiPort;
import cafe.woden.ircclient.ui.backend.BackendUiProfileProvider;
import cafe.woden.ircclient.ui.bus.ActiveInputRouter;
import cafe.woden.ircclient.ui.bus.OutboundLineBus;
import cafe.woden.ircclient.ui.bus.TargetActivationBus;
import cafe.woden.ircclient.ui.chat.transcript.ChatTranscriptStore;
import cafe.woden.ircclient.ui.chat.transcript.message.ReactionChipActionHandler;
import cafe.woden.ircclient.ui.controls.ConnectButton;
import cafe.woden.ircclient.ui.controls.DisconnectButton;
import cafe.woden.ircclient.ui.coordinator.MessageActionCapabilityPolicy;
import cafe.woden.ircclient.ui.ignore.IgnoreListDialog;
import cafe.woden.ircclient.ui.input.CommandHistoryStore;
import cafe.woden.ircclient.ui.memoserv.MemoServPanel;
import cafe.woden.ircclient.ui.servertree.ServerTreeDockable;
import cafe.woden.ircclient.ui.settings.UiSettingsBus;
import cafe.woden.ircclient.ui.settings.spellcheck.SpellcheckSettingsBus;
import cafe.woden.ircclient.ui.shell.StatusBar;
import cafe.woden.ircclient.ui.terminal.ConsoleTeeService;
import cafe.woden.ircclient.ui.terminal.TerminalDockable;
import cafe.woden.ircclient.ui.userlist.NickContextMenuFactory;
import cafe.woden.ircclient.ui.userlist.UserListDockable;
import cafe.woden.ircclient.util.VirtualThreads;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.processors.PublishProcessor;
import io.reactivex.rxjava3.subjects.CompletableSubject;
import io.reactivex.rxjava3.subscribers.TestSubscriber;
import java.awt.Component;
import java.awt.Container;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import javax.swing.JButton;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.text.DefaultStyledDocument;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;

class ChatDockableWiringSmokeTest {

  @Test
  void startupScrollCallbacksWaitForReadMarkerCoordinator() throws Exception {
    AtomicReference<Throwable> uncaught = new AtomicReference<>();
    Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
    Thread.setDefaultUncaughtExceptionHandler(
        (thread, failure) -> uncaught.compareAndSet(null, failure));
    Fixture fixture = null;
    try {
      fixture = createFixture(mock(ExecutorService.class), mock(ExecutorService.class), true);
      flushEdt();
      assertNull(uncaught.get(), "startup must not call an uninitialized scroll-state coordinator");
    } finally {
      try {
        if (fixture != null) fixture.shutdown(false);
      } finally {
        Thread.setDefaultUncaughtExceptionHandler(previous);
      }
    }
  }

  @Test
  void targetSelectionUsesInjectedTypingPort() throws Exception {
    Fixture fixture = createFixture();
    try {
      TargetRef target = new TargetRef("libera", "#ircafe");
      when(fixture.transcripts.document(target)).thenReturn(new DefaultStyledDocument());
      when(fixture.transcripts.readMarkerJumpOffset(target)).thenReturn(-1);
      when(fixture.typingPort.isTypingAvailable("libera")).thenReturn(true);

      onEdt(() -> fixture.chat.setActiveTarget(target));
      flushEdt();

      verify(fixture.typingPort, atLeastOnce()).isTypingAvailable("libera");
    } finally {
      fixture.shutdown();
    }
  }

  @Test
  void memoServRefreshUsesInteractionPortAndShutdownDisposesPendingSend() throws Exception {
    Fixture fixture = createFixture();
    CompletableSubject pending = CompletableSubject.create();
    TestSubscriber<TargetRef> activations = fixture.activationBus.stream().test();
    TestSubscriber<String> outbound = fixture.outboundBus.stream().test();
    try {
      when(fixture.irc.sendRaw("libera", "PRIVMSG MemoServ :LIST")).thenReturn(pending);
      TargetRef target = TargetRef.memoServ("libera");
      onEdt(() -> fixture.chat.setActiveTarget(target));
      flushEdt();
      JButton refresh =
          onEdtCall(() -> findByName(fixture.chat, JButton.class, "memoserv.refreshButton"));
      assertNotNull(refresh);

      onEdt(() -> refresh.doClick(0));

      verify(fixture.irc).sendRaw("libera", "PRIVMSG MemoServ :LIST");
      activations.assertValue(target);
      outbound.assertNoValues();
      assertTrue(pending.hasObservers());
      onEdt(fixture.chat::shutdown);
      assertFalse(pending.hasObservers());
    } finally {
      activations.cancel();
      outbound.cancel();
      fixture.shutdown();
    }
  }

  @Test
  void memoTextIsOnlyLoggedAtDebugEvenWhenSendingFails() throws Exception {
    Fixture fixture = createFixture();
    Logger logger = (Logger) LoggerFactory.getLogger("cafe.woden.ircclient.ui");
    Level previousLevel = logger.getLevel();
    ListAppender<ILoggingEvent> logs = new ListAppender<>();
    logs.start();
    logger.addAppender(logs);
    logger.setLevel(Level.DEBUG);
    try {
      String command = "SEND alice secret memo";
      when(fixture.irc.sendRaw("libera", "PRIVMSG MemoServ :" + command))
          .thenReturn(Completable.error(new IllegalStateException("offline")));
      onEdt(() -> fixture.chat.setActiveTarget(TargetRef.memoServ("libera")));
      flushEdt();

      onEdt(() -> emitMemoServCommand(fixture.chat, command));
      swingUiPort(fixture)
          .observeMemoServNotice(
              "libera", Instant.EPOCH, "MemoServ", "Memo 1 from alice: secret reply");
      swingUiPort(fixture)
          .observeMemoServNotice("libera", Instant.EPOCH, "MemoServ", "a secret status line");
      flushEdt();
    } finally {
      logger.setLevel(previousLevel);
      logger.detachAppender(logs);
      fixture.shutdown();
    }

    assertTrue(
        logs.list.stream()
            .anyMatch(event ->
                event.getLevel() == Level.WARN
                    && event.getFormattedMessage().contains("command send failed")));
    assertEquals(
        Set.of(Level.DEBUG),
        logs.list.stream()
            .filter(event -> event.getFormattedMessage().contains("secret"))
            .map(ILoggingEvent::getLevel)
            .collect(Collectors.toSet()));
  }

  @Test
  void reactionChipUsesInteractionPortNicknameToRemoveOwnReaction() throws Exception {
    Fixture fixture = createFixture();
    TestSubscriber<String> outbound = fixture.outboundBus.stream().test();
    TestSubscriber<TargetRef> activations = fixture.activationBus.stream().test();
    try {
      TargetRef target = new TargetRef("libera", "#ircafe");
      when(fixture.irc.currentNick("libera")).thenReturn(Optional.of("me"));
      when(fixture.messageActionCapabilityPolicy.canUnreact("libera")).thenReturn(true);
      when(fixture.transcripts.hasReactionFromNick(target, "m-42", ":+1:", "me")).thenReturn(true);
      ArgumentCaptor<ReactionChipActionHandler> handler =
          ArgumentCaptor.forClass(ReactionChipActionHandler.class);
      verify(fixture.transcripts).setReactionChipActionHandler(handler.capture());

      onEdt(() -> handler.getValue().onReactionAction(target, "m-42", ":+1:", false));

      verify(fixture.irc).currentNick("libera");
      activations.assertValue(target);
      outbound.assertValue("/unreact m-42 :+1:");
    } finally {
      outbound.cancel();
      activations.cancel();
      fixture.shutdown();
    }
  }

  @Test
  void setActiveTargetRoutesUiOnlyAndTranscriptViews() throws Exception {
    Fixture fixture = createFixture();
    try {
      TargetRef channelTarget = new TargetRef("libera", "#ircafe");
      when(fixture.transcripts.document(channelTarget)).thenReturn(new DefaultStyledDocument());
      when(fixture.transcripts.readMarkerJumpOffset(channelTarget)).thenReturn(-1);

      onEdt(() -> fixture.chat.setActiveTarget(TargetRef.channelList("libera")));
      flushEdt();

      assertEquals("Channel List", onEdtCall(fixture.chat::getTabText));
      verify(fixture.serverTree).managedChannelsForServer("libera");

      onEdt(() -> fixture.chat.setActiveTarget(TargetRef.ignores("libera")));
      flushEdt();

      assertEquals("Ignores", onEdtCall(fixture.chat::getTabText));

      onEdt(() -> fixture.chat.setActiveTarget(TargetRef.applicationPlugins()));
      flushEdt();

      assertEquals("Plugins", onEdtCall(fixture.chat::getTabText));

      onEdt(() -> fixture.chat.setActiveTarget(channelTarget));
      flushEdt();

      assertEquals("#ircafe", onEdtCall(fixture.chat::getTabText));
      verify(fixture.transcripts).ensureTargetExists(channelTarget);
      verify(fixture.transcripts).document(channelTarget);
    } finally {
      fixture.shutdown();
    }
  }

  @Test
  void transcriptInteractionsPublishThroughWiredBuses() throws Exception {
    Fixture fixture = createFixture();
    try {
      TargetRef channelTarget = new TargetRef("libera", "#ircafe");
      when(fixture.transcripts.document(channelTarget)).thenReturn(new DefaultStyledDocument());
      when(fixture.transcripts.readMarkerJumpOffset(channelTarget)).thenReturn(-1);

      TestSubscriber<TargetRef> activations = fixture.activationBus.stream().test();
      TestSubscriber<String> outbound = fixture.outboundBus.stream().test();
      TestSubscriber<PrivateMessageRequest> privateMessages =
          fixture.chat.privateMessageRequests().test();

      AtomicReference<Boolean> channelHandled = new AtomicReference<>(false);
      AtomicReference<Boolean> nickHandled = new AtomicReference<>(false);
      onEdt(() -> {
        fixture.chat.setActiveTarget(channelTarget);
        fixture.chat.onTranscriptClicked();
        channelHandled.set(fixture.chat.onChannelClicked("#kotlin"));
        nickHandled.set(fixture.chat.onNickClicked("alice"));
      });
      flushEdt();

      assertTrue(Boolean.TRUE.equals(channelHandled.get()));
      assertTrue(Boolean.TRUE.equals(nickHandled.get()));
      activations.assertValues(channelTarget, channelTarget);
      outbound.assertValue("/join #kotlin");
      privateMessages.assertValue(new PrivateMessageRequest("libera", "alice"));
    } finally {
      fixture.shutdown();
    }
  }

  @Test
  void monitorTargetSelectionAndPresenceUpdatesRefreshMonitorRows() throws Exception {
    Fixture fixture = createFixture();
    try {
      when(fixture.monitorListService.listNicks("libera")).thenReturn(List.of("alice", "bob"));

      onEdt(() -> fixture.chat.setActiveTarget(TargetRef.monitorGroup("libera")));
      flushEdt();

      assertEquals("Monitor", onEdtCall(fixture.chat::getTabText));
      JTable monitorTable =
          onEdtCall(() -> findByName(fixture.chat, JTable.class, "monitor.table"));
      assertNotNull(monitorTable);
      assertEquals(2, onEdtCall(monitorTable::getRowCount));
      assertEquals("Unknown", onEdtCall(() -> statusForNick(monitorTable, "alice")));

      onEdt(() -> fixture.chat.setPrivateMessageOnlineState("libera", "alice", true));
      flushEdt();

      assertEquals("Online", onEdtCall(() -> statusForNick(monitorTable, "alice")));
      assertEquals("Unknown", onEdtCall(() -> statusForNick(monitorTable, "bob")));
    } finally {
      fixture.shutdown();
    }
  }

  @Test
  void onTargetClosedRemovesDraftCacheEntry() throws Exception {
    Fixture fixture = createFixture();
    try {
      TargetRef first = new TargetRef("libera", "#first");
      TargetRef second = new TargetRef("libera", "#second");
      when(fixture.transcripts.document(first)).thenReturn(new DefaultStyledDocument());
      when(fixture.transcripts.readMarkerJumpOffset(first)).thenReturn(-1);
      when(fixture.transcripts.document(second)).thenReturn(new DefaultStyledDocument());
      when(fixture.transcripts.readMarkerJumpOffset(second)).thenReturn(-1);

      onEdt(() -> {
        fixture.chat.setActiveTarget(first);
        fixture.chat.setActiveTarget(second);
      });
      flushEdt();

      Map<?, ?> before = onEdtCall(() -> draftMapSnapshot(fixture.chat));
      assertTrue(before.containsKey(first));

      onEdt(() -> fixture.chat.onTargetClosed(first));
      flushEdt();

      Map<?, ?> after = onEdtCall(() -> draftMapSnapshot(fixture.chat));
      assertTrue(!after.containsKey(first));
    } finally {
      fixture.shutdown();
    }
  }

  static Fixture createFixture() throws Exception {
    return createFixture(
        VirtualThreads.newSingleThreadExecutor("test-chat-dockable-wiring-log-viewer"),
        VirtualThreads.newSingleThreadExecutor("test-chat-dockable-wiring-interceptor"));
  }

  @Test
  void shutdownDoesNotCloseSharedPanelExecutors() throws Exception {
    ExecutorService logViewerExecutor = mock(ExecutorService.class);
    ExecutorService interceptorRefreshExecutor = mock(ExecutorService.class);
    Fixture fixture = createFixture(logViewerExecutor, interceptorRefreshExecutor);
    try {
      fixture.shutdown(false);
      verify(logViewerExecutor, never()).shutdownNow();
      verify(interceptorRefreshExecutor, never()).shutdownNow();
    } finally {
      fixture.shutdown(false);
    }
  }

  private static Fixture createFixture(
      ExecutorService logViewerExecutor, ExecutorService interceptorRefreshExecutor)
      throws Exception {
    return createFixture(logViewerExecutor, interceptorRefreshExecutor, false);
  }

  private static Fixture createFixture(
      ExecutorService logViewerExecutor,
      ExecutorService interceptorRefreshExecutor,
      boolean constructOffEdt)
      throws Exception {
    ChatTranscriptStore transcripts = mock(ChatTranscriptStore.class);
    ServerTreeDockable serverTree = mock(ServerTreeDockable.class);
    PublishProcessor<String> channelChanges = PublishProcessor.create();
    when(serverTree.managedChannelsChangedByServer()).thenReturn(channelChanges);
    when(serverTree.openChannelsForServer(anyString())).thenReturn(List.of());
    when(serverTree.managedChannelsForServer(anyString())).thenReturn(List.of());
    when(serverTree.channelSortModeForServer(anyString()))
        .thenReturn(ServerTreeDockable.ChannelSortMode.CUSTOM);

    NotificationStore notificationStore = new NotificationStore();
    TargetActivationBus activationBus = new TargetActivationBus();
    OutboundLineBus outboundBus = new OutboundLineBus();
    IrcMediatorInteractionPort irc = mock(IrcMediatorInteractionPort.class);
    IrcTypingPort typingPort = mock(IrcTypingPort.class);
    ModeRoutingPort modeRoutingState = mock(ModeRoutingPort.class);
    ServerIsupportStatePort serverIsupportState = mock(ServerIsupportStatePort.class);
    BackendUiProfileProvider backendUiProfileProvider = mock(BackendUiProfileProvider.class);
    MessageActionCapabilityPolicy messageActionCapabilityPolicy =
        mock(MessageActionCapabilityPolicy.class);
    ActiveInputRouter activeInputRouter = new ActiveInputRouter();
    IgnoreListService ignoreListService = mock(IgnoreListService.class);
    IgnoreStatusService ignoreStatusService = mock(IgnoreStatusService.class);
    IgnoreListDialog ignoreListDialog = mock(IgnoreListDialog.class);
    MonitorListService monitorListService = mock(MonitorListService.class);
    PublishProcessor<MonitorListService.Change> monitorChanges = PublishProcessor.create();
    when(monitorListService.changes()).thenReturn(monitorChanges);
    when(monitorListService.listNicks(anyString())).thenReturn(List.of());
    UserListStore userListStore = mock(UserListStore.class);
    when(userListStore.get(anyString(), anyString())).thenReturn(List.of());
    UserListDockable usersDock = mock(UserListDockable.class);
    NickContextMenuFactory nickContextMenuFactory = new NickContextMenuFactory();
    ServerProxyResolver proxyResolver = mock(ServerProxyResolver.class);
    ChatHistoryService chatHistoryService = mock(ChatHistoryService.class);
    ChannelMetadataPort channelMetadataStore = mock(ChannelMetadataPort.class);
    ChatLogViewerService chatLogViewerService = mock(ChatLogViewerService.class);
    InterceptorStore interceptorStore = mock(InterceptorStore.class);
    PublishProcessor<InterceptorStore.Change> interceptorChanges = PublishProcessor.create();
    when(interceptorStore.changes()).thenReturn(interceptorChanges);
    DccTransferStore dccTransferStore = new DccTransferStore();
    TerminalDockable terminalDockable = new TerminalDockable(mock(ConsoleTeeService.class));
    UiSettingsBus settingsBus = mock(UiSettingsBus.class);
    when(settingsBus.get()).thenReturn(null);
    SpellcheckSettingsBus spellcheckSettingsBus = mock(SpellcheckSettingsBus.class);
    CommandHistoryStore commandHistoryStore = mock(CommandHistoryStore.class);
    InstalledPluginsPort installedPluginsPort = new InstalledPluginsPort() {};
    SlashCommandPresentationCatalog slashCommandPresentationCatalog =
        new SlashCommandPresentationCatalog(List.of(), BackendNamedCommandCatalog.empty());

    AtomicReference<ChatDockable> holder = new AtomicReference<>();
    ThrowingRunnable createChat =
        () ->
            holder.set(
                new ChatDockable(
                    transcripts,
                    serverTree,
                    notificationStore,
                    activationBus,
                    outboundBus,
                    irc,
                    typingPort,
                    mock(Ircv3ReadMarkerFeatureSupport.class),
                    backendUiProfileProvider,
                    messageActionCapabilityPolicy,
                    activeInputRouter,
                    ignoreListService,
                    ignoreStatusService,
                    userListStore,
                    nickContextMenuFactory,
                    proxyResolver,
                    chatHistoryService,
                    mock(MessageTranslationDispatcher.class),
                    mock(MessageTranslationSettingsBus.class),
                    null,
                    channelMetadataStore,
                    new NoOpChatRedactionAuditService(),
                    interceptorStore,
                    installedPluginsPort,
                    slashCommandPresentationCatalog,
                    settingsBus,
                    spellcheckSettingsBus,
                    commandHistoryStore,
                    new ChatTargetViewsFactory(
                        notificationStore,
                        interceptorStore,
                        serverTree,
                        activationBus,
                        outboundBus,
                        irc,
                        modeRoutingState,
                        serverIsupportState,
                        backendUiProfileProvider,
                        userListStore,
                        usersDock,
                        ignoreListDialog,
                        monitorListService,
                        dccTransferStore,
                        chatLogViewerService,
                        terminalDockable,
                        null,
                        null,
                        null,
                        installedPluginsPort,
                        logViewerExecutor,
                        interceptorRefreshExecutor)));
    if (constructOffEdt) {
      when(backendUiProfileProvider.profileForServer(""))
          .thenAnswer(invocation -> {
            // Spring builds this bean off the EDT. Drain callbacks midway through construction
            // so this test exercises startup ordering without relying on a timing race.
            flushEdt();
            return null;
          });
      createChat.run();
    } else {
      onEdt(createChat);
    }

    return new Fixture(
        holder.get(),
        irc,
        typingPort,
        transcripts,
        serverTree,
        activationBus,
        outboundBus,
        monitorListService,
        messageActionCapabilityPolicy,
        logViewerExecutor,
        interceptorRefreshExecutor,
        notificationStore,
        dccTransferStore,
        ignoreListDialog,
        chatHistoryService,
        List.of(channelChanges, monitorChanges, interceptorChanges));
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
    SwingUtilities.invokeAndWait(() -> {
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
    AtomicReference<T> out = new AtomicReference<>();
    SwingUtilities.invokeAndWait(() -> {
      try {
        out.set(supplier.get());
      } catch (Exception e) {
        throw new RuntimeException(e);
      }
    });
    return out.get();
  }

  private static void flushEdt() throws InvocationTargetException, InterruptedException {
    if (SwingUtilities.isEventDispatchThread()) return;
    SwingUtilities.invokeAndWait(() -> {});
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

  static <T extends Component> T findByType(Component root, Class<T> type) {
    if (type.isInstance(root)) return type.cast(root);
    if (!(root instanceof Container container)) return null;
    for (Component child : container.getComponents()) {
      T found = findByType(child, type);
      if (found != null) return found;
    }
    return null;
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

  private static Map<?, ?> draftMapSnapshot(ChatDockable chat) throws Exception {
    Field field = ChatDockable.class.getDeclaredField("draftByTarget");
    field.setAccessible(true);
    Object value = field.get(chat);
    if (!(value instanceof Map<?, ?> map)) return Map.of();
    return Map.copyOf(map);
  }

  private static void emitMemoServCommand(ChatDockable chat, String command) throws Exception {
    MemoServPanel panel = findByType(chat, MemoServPanel.class);
    Method emit = MemoServPanel.class.getDeclaredMethod("emitMemoServCommand", String.class);
    emit.setAccessible(true);
    emit.invoke(panel, command);
  }

  @FunctionalInterface
  private interface ThrowingRunnable {
    void run() throws Exception;
  }

  @FunctionalInterface
  private interface ThrowingSupplier<T> {
    T get() throws Exception;
  }

  private static SwingUiPort swingUiPort(Fixture fixture) {
    return new SwingUiPort(
        fixture.serverTree,
        fixture.chat,
        fixture.transcripts,
        mock(MentionPatternRegistry.class),
        new NotificationStore(),
        mock(UserListDockable.class),
        mock(StatusBar.class),
        mock(ConnectButton.class),
        mock(DisconnectButton.class),
        new TargetActivationBus(),
        new OutboundLineBus(),
        mock(ChatDockManager.class),
        new ActiveInputRouter());
  }

  record Fixture(
      ChatDockable chat,
      IrcMediatorInteractionPort irc,
      IrcTypingPort typingPort,
      ChatTranscriptStore transcripts,
      ServerTreeDockable serverTree,
      TargetActivationBus activationBus,
      OutboundLineBus outboundBus,
      MonitorListService monitorListService,
      MessageActionCapabilityPolicy messageActionCapabilityPolicy,
      ExecutorService logViewerExecutor,
      ExecutorService interceptorRefreshExecutor,
      NotificationStore notificationStore,
      DccTransferStore dccTransferStore,
      IgnoreListDialog ignoreListDialog,
      ChatHistoryService chatHistoryService,
      List<PublishProcessor<?>> changesElsewhere) {
    void shutdown() throws Exception {
      shutdown(true);
    }

    void shutdown(boolean shutdownSharedExecutors) throws Exception {
      onEdt(chat::shutdown);
      flushEdt();
      if (!shutdownSharedExecutors) return;
      try {
        logViewerExecutor.shutdownNow();
      } catch (Exception ignored) {
      }
      try {
        interceptorRefreshExecutor.shutdownNow();
      } catch (Exception ignored) {
      }
    }
  }
}

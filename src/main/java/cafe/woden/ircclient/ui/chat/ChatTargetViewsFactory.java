package cafe.woden.ircclient.ui.chat;

import cafe.woden.ircclient.app.api.MonitorRosterPort;
import cafe.woden.ircclient.config.api.InstalledPluginsPort;
import cafe.woden.ircclient.config.execution.ExecutorConfig;
import cafe.woden.ircclient.dcc.api.DccTransferQueryPort;
import cafe.woden.ircclient.diagnostics.api.ApplicationDiagnosticsPort;
import cafe.woden.ircclient.diagnostics.api.JfrRuntimeEventsPort;
import cafe.woden.ircclient.diagnostics.api.SpringRuntimeEventsPort;
import cafe.woden.ircclient.interceptors.api.InterceptorStorePort;
import cafe.woden.ircclient.irc.port.IrcMediatorInteractionPort;
import cafe.woden.ircclient.irc.roster.UserListPort;
import cafe.woden.ircclient.logging.viewer.ChatLogViewerService;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.notifications.api.NotificationStorePort;
import cafe.woden.ircclient.state.api.ModeRoutingPort;
import cafe.woden.ircclient.state.api.ServerIsupportStatePort;
import cafe.woden.ircclient.ui.application.ApplicationDiagnosticsPanels;
import cafe.woden.ircclient.ui.backend.BackendUiProfileProvider;
import cafe.woden.ircclient.ui.bus.OutboundLineBus;
import cafe.woden.ircclient.ui.bus.TargetActivationBus;
import cafe.woden.ircclient.ui.channellist.ChannelListPanel;
import cafe.woden.ircclient.ui.coordinator.ChatBanListCoordinator;
import cafe.woden.ircclient.ui.coordinator.ChatChannelListCoordinator;
import cafe.woden.ircclient.ui.coordinator.ChatInterceptorCoordinator;
import cafe.woden.ircclient.ui.coordinator.ChatMemoServCoordinator;
import cafe.woden.ircclient.ui.coordinator.ChatMonitorCoordinator;
import cafe.woden.ircclient.ui.coordinator.ChatTargetViewRouter;
import cafe.woden.ircclient.ui.dcc.DccTransfersPanel;
import cafe.woden.ircclient.ui.ignore.IgnoreListDialog;
import cafe.woden.ircclient.ui.ignore.IgnoresPanel;
import cafe.woden.ircclient.ui.interceptors.InterceptorPanel;
import cafe.woden.ircclient.ui.logviewer.LogViewerPanel;
import cafe.woden.ircclient.ui.memoserv.MemoServPanel;
import cafe.woden.ircclient.ui.monitor.MonitorPanel;
import cafe.woden.ircclient.ui.notifications.NotificationsPanel;
import cafe.woden.ircclient.ui.servertree.ServerTreeDockable;
import cafe.woden.ircclient.ui.terminal.TerminalDockable;
import cafe.woden.ircclient.ui.userlist.UserListDockable;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import java.awt.CardLayout;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.jmolecules.architecture.layered.InterfaceLayer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/** Builds the views that a chat dock shows in place of a chat, such as the channel list. */
@Component
@InterfaceLayer
@Lazy
@RequiredArgsConstructor
public class ChatTargetViewsFactory {

  @NonNull private final NotificationStorePort notificationStore;
  @NonNull private final InterceptorStorePort interceptorStore;
  @NonNull private final ServerTreeDockable serverTree;
  @NonNull private final TargetActivationBus activationBus;
  @NonNull private final OutboundLineBus outboundBus;
  @NonNull private final IrcMediatorInteractionPort irc;
  @NonNull private final ModeRoutingPort modeRoutingState;
  @NonNull private final ServerIsupportStatePort serverIsupportState;
  @NonNull private final BackendUiProfileProvider backendUiProfileProvider;
  @NonNull private final UserListPort userListStore;
  @NonNull private final UserListDockable usersDock;
  @NonNull private final IgnoreListDialog ignoreListDialog;
  @NonNull private final MonitorRosterPort monitorRoster;
  @NonNull private final DccTransferQueryPort dccTransferStore;
  @NonNull private final ChatLogViewerService chatLogViewerService;
  @NonNull private final TerminalDockable terminal;
  private final ApplicationDiagnosticsPort applicationDiagnostics;
  private final JfrRuntimeEventsPort jfrRuntimeEvents;
  private final SpringRuntimeEventsPort springRuntimeEvents;
  @NonNull private final InstalledPluginsPort installedPlugins;

  @Qualifier(ExecutorConfig.UI_LOG_VIEWER_EXECUTOR)
  @NonNull
  private final ExecutorService logViewerExecutor;

  @Qualifier(ExecutorConfig.UI_INTERCEPTOR_REFRESH_EXECUTOR)
  @NonNull
  private final ExecutorService interceptorRefreshExecutor;

  /** What the views need from the dock that shows them. */
  interface Host {
    java.awt.Component component();

    TargetRef activeTarget();

    String topicFor(TargetRef channel);

    /** Selects the target, then scrolls to the message. */
    void showMessage(TargetRef target, String messageId);

    /** Scrolls to the next line added if the chat is at its end now. */
    void keepShowingNewestLine();

    void updateTitle();
  }

  /** Builds the views of one dock. They do nothing until they are opened. */
  ChatTargetViews create(Host host) {
    Objects.requireNonNull(host, "host");
    CompositeDisposable disposables = new CompositeDisposable();

    ChannelListPanel channelListPanel = new ChannelListPanel();
    channelListPanel.setModeVocabularyProvider(serverIsupportState::vocabularyForServer);
    channelListPanel.setBackendUiProfile(backendUiProfileProvider.profileForServer(""));
    ChatBanListCoordinator banLists = new ChatBanListCoordinator(channelListPanel);
    ChatChannelListCoordinator channelListCoordinator =
        new ChatChannelListCoordinator(
            channelListPanel,
            serverTree,
            outboundBus,
            userListStore,
            usersDock,
            host::activeTarget,
            serverId -> irc.currentNick(serverId).orElse(""),
            (serverId, channel) -> host.topicFor(new TargetRef(serverId, channel)),
            banLists::snapshot,
            irc,
            modeRoutingState);

    MemoServPanel memoServPanel = new MemoServPanel();
    ChatMemoServCoordinator memoServ =
        new ChatMemoServCoordinator(
            memoServPanel, host::activeTarget, activationBus, irc, disposables);

    MonitorPanel monitorPanel = createMonitorPanel(host);
    ChatMonitorCoordinator monitor =
        new ChatMonitorCoordinator(monitorPanel, monitorRoster, host::activeTarget);

    InterceptorPanel interceptorPanel =
        new InterceptorPanel(interceptorStore, interceptorRefreshExecutor);
    ChatInterceptorCoordinator interceptors =
        new ChatInterceptorCoordinator(
            interceptorStore,
            interceptorPanel,
            host::activeTarget,
            host::updateTitle,
            serverTree::selectTarget,
            host::showMessage);

    NotificationsPanel notificationsPanel = createNotificationsPanel(host);
    IgnoresPanel ignoresPanel = createIgnoresPanel(host);
    DccTransfersPanel dccTransfersPanel = createDccTransfersPanel(host);
    LogViewerPanel logViewerPanel =
        new LogViewerPanel(
            chatLogViewerService, serverTree::openChannelsForServer, logViewerExecutor);
    ApplicationDiagnosticsPanels diagnostics =
        ApplicationDiagnosticsPanels.create(
            applicationDiagnostics, jfrRuntimeEvents, springRuntimeEvents, installedPlugins);

    JPanel cards = new JPanel(new CardLayout());
    cards.add(notificationsPanel, ChatTargetViewRouter.CARD_NOTIFICATIONS);
    cards.add(channelListPanel, ChatTargetViewRouter.CARD_CHANNEL_LIST);
    cards.add(memoServPanel, ChatTargetViewRouter.CARD_MEMOSERV);
    cards.add(ignoresPanel, ChatTargetViewRouter.CARD_IGNORES);
    cards.add(dccTransfersPanel, ChatTargetViewRouter.CARD_DCC_TRANSFERS);
    cards.add(monitorPanel, ChatTargetViewRouter.CARD_MONITOR);
    cards.add(logViewerPanel, ChatTargetViewRouter.CARD_LOG_VIEWER);
    cards.add(interceptorPanel, ChatTargetViewRouter.CARD_INTERCEPTOR);
    cards.add(diagnostics.unhandledErrors(), ChatTargetViewRouter.CARD_APP_UNHANDLED_ERRORS);
    cards.add(diagnostics.assertjSwing(), ChatTargetViewRouter.CARD_APP_ASSERTJ);
    cards.add(diagnostics.jhiccup(), ChatTargetViewRouter.CARD_APP_JHICCUP);
    cards.add(diagnostics.inboundDedup(), ChatTargetViewRouter.CARD_APP_INBOUND_DEDUP);
    cards.add(diagnostics.plugins(), ChatTargetViewRouter.CARD_APP_PLUGINS);
    cards.add(diagnostics.jfr(), ChatTargetViewRouter.CARD_APP_JFR);
    cards.add(diagnostics.springEvents(), ChatTargetViewRouter.CARD_APP_SPRING);
    cards.add(terminal, ChatTargetViewRouter.CARD_TERMINAL);
    ChatTargetViewRouter router =
        new ChatTargetViewRouter(
            cards,
            notificationsPanel,
            channelListPanel,
            memoServPanel,
            ignoresPanel,
            dccTransfersPanel,
            monitorPanel,
            logViewerPanel,
            interceptorPanel,
            diagnostics,
            channelListCoordinator::refreshManagedChannelsCard,
            monitor::refreshMonitorRows,
            backendUiProfileProvider::profileForServer);

    return new ChatTargetViews(
        cards,
        channelListPanel,
        router,
        channelListCoordinator,
        banLists,
        memoServ,
        monitor,
        interceptors,
        disposables,
        List.of(notificationsPanel, dccTransfersPanel, logViewerPanel, interceptorPanel));
  }

  private NotificationsPanel createNotificationsPanel(Host host) {
    NotificationsPanel panel = new NotificationsPanel(notificationStore);
    panel.setOnSelectTarget(serverTree::selectTarget);
    panel.setOnJumpToMessage(host::showMessage);
    return panel;
  }

  private DccTransfersPanel createDccTransfersPanel(Host host) {
    DccTransfersPanel panel = new DccTransfersPanel(dccTransferStore);
    panel.setOnEmitCommand(line -> {
      String command = Objects.toString(line, "").trim();
      TargetRef target = host.activeTarget();
      if (command.isEmpty() || target == null || !target.isDccTransfers()) return;
      activationBus.activate(target);
      host.keepShowingNewestLine();
      outboundBus.emit(command);
    });
    return panel;
  }

  private MonitorPanel createMonitorPanel(Host host) {
    MonitorPanel panel = new MonitorPanel();
    panel.setOnEmitCommand(line -> {
      String command = Objects.toString(line, "").trim();
      TargetRef target = host.activeTarget();
      if (command.isEmpty() || target == null || !target.isMonitorGroup()) return;
      activationBus.activate(target);
      // Ensure activation has a chance to propagate before command handling.
      SwingUtilities.invokeLater(() -> outboundBus.emit(command));
    });
    return panel;
  }

  private IgnoresPanel createIgnoresPanel(Host host) {
    IgnoresPanel panel = new IgnoresPanel();
    panel.setOnOpenIgnoreDialog(target -> {
      String serverId = ignoreScopeServerId(target);
      if (serverId.isEmpty()) return;
      ignoreListDialog.open(SwingUtilities.getWindowAncestor(host.component()), serverId);
    });
    return panel;
  }

  private static String ignoreScopeServerId(TargetRef target) {
    if (target == null) return "";
    String serverId = Objects.toString(target.serverId(), "").trim();
    if (serverId.isEmpty()) return "";
    String network = Objects.toString(target.networkQualifierToken(), "").trim();
    return network.isEmpty() ? serverId : TargetRef.withNetworkQualifier(serverId, network);
  }
}

package cafe.woden.ircclient.ui.chat;

import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.channellist.ChannelListPanel;
import cafe.woden.ircclient.ui.coordinator.ChatBanListCoordinator;
import cafe.woden.ircclient.ui.coordinator.ChatChannelListCoordinator;
import cafe.woden.ircclient.ui.coordinator.ChatInterceptorCoordinator;
import cafe.woden.ircclient.ui.coordinator.ChatMemoServCoordinator;
import cafe.woden.ircclient.ui.coordinator.ChatMonitorCoordinator;
import cafe.woden.ircclient.ui.coordinator.ChatTargetViewRouter;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import javax.swing.JComponent;
import javax.swing.JPanel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The main area of one chat dock: the chat itself, or the view that the selected target needs. */
final class ChatTargetViews {

  private static final Logger log = LoggerFactory.getLogger(ChatTargetViews.class);

  private final JPanel cards;
  private final ChannelListPanel channelList;
  private final ChatTargetViewRouter router;
  private final ChatChannelListCoordinator channelListCoordinator;
  private final ChatBanListCoordinator banLists;
  private final ChatMemoServCoordinator memoServ;
  private final ChatMonitorCoordinator monitor;
  private final ChatInterceptorCoordinator interceptors;
  private final CompositeDisposable disposables;
  private final List<AutoCloseable> closeables;

  /**
   * @param disposables stopped when the views are closed
   * @param closeables views that must be closed
   */
  ChatTargetViews(
      JPanel cards,
      ChannelListPanel channelList,
      ChatTargetViewRouter router,
      ChatChannelListCoordinator channelListCoordinator,
      ChatBanListCoordinator banLists,
      ChatMemoServCoordinator memoServ,
      ChatMonitorCoordinator monitor,
      ChatInterceptorCoordinator interceptors,
      CompositeDisposable disposables,
      List<AutoCloseable> closeables) {
    this.cards = Objects.requireNonNull(cards, "cards");
    this.channelList = Objects.requireNonNull(channelList, "channelList");
    this.router = Objects.requireNonNull(router, "router");
    this.channelListCoordinator =
        Objects.requireNonNull(channelListCoordinator, "channelListCoordinator");
    this.banLists = Objects.requireNonNull(banLists, "banLists");
    this.memoServ = Objects.requireNonNull(memoServ, "memoServ");
    this.monitor = Objects.requireNonNull(monitor, "monitor");
    this.interceptors = Objects.requireNonNull(interceptors, "interceptors");
    this.disposables = Objects.requireNonNull(disposables, "disposables");
    this.closeables = List.copyOf(closeables);
  }

  /** Shows the chat and starts following changes made elsewhere. Call once. */
  void open(JComponent chat) {
    cards.add(chat, ChatTargetViewRouter.CARD_TRANSCRIPT);
    memoServ.bind();
    channelListCoordinator.bind(disposables);
    interceptors.bind(disposables);
    monitor.bind(disposables);
    router.showTranscriptCard();
  }

  JComponent component() {
    return cards;
  }

  ChatTargetViewRouter.TargetViewType route(TargetRef target) {
    return router.route(target);
  }

  void onActiveTargetChanged(TargetRef previous, TargetRef next) {
    interceptors.onActiveTargetChanged(previous, next);
  }

  ChannelListPanel channelList() {
    return channelList;
  }

  ChatBanListCoordinator banLists() {
    return banLists;
  }

  ChatMonitorCoordinator monitor() {
    return monitor;
  }

  void observeMemoServNotice(String serverId, Instant at, String from, String text) {
    memoServ.observeNotice(serverId, at, from, text);
  }

  /** Stops following changes and closes every view, even if one of them fails. */
  void close() {
    closeQuietly(disposables::dispose);
    closeables.forEach(ChatTargetViews::closeQuietly);
  }

  private static void closeQuietly(AutoCloseable part) {
    try {
      part.close();
    } catch (Exception e) {
      log.debug("[ircafe] could not close part of the chat views", e);
    }
  }
}

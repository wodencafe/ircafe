package cafe.woden.ircclient.ui.servertree.state;

import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.notifications.api.NotificationQueryPort;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.tree.DefaultMutableTreeNode;

/** The notification counts and "(auto)" marks shown in one tree. */
public final class ServerTreeNodeBadges {

  private final ServerTreeNodeBadgeUpdater updater;
  private final ServerTreeNodeBadgeUpdater.Context context;

  /** Creates the badges of a tree; without a notification store, there are no counts. */
  public ServerTreeNodeBadges(
      ServerTreeNodeBadgeUpdater updater,
      NotificationQueryPort notificationStore,
      Set<String> ephemeralServerIds,
      Map<TargetRef, DefaultMutableTreeNode> leaves,
      Consumer<DefaultMutableTreeNode> nodeChanged,
      Function<String, DefaultMutableTreeNode> serverNode) {
    this.updater = Objects.requireNonNull(updater, "updater");
    this.context =
        ServerTreeNodeBadgeUpdater.context(
            notificationStore, ephemeralServerIds, leaves, nodeChanged, serverNode);
  }

  /** Shows how many notifications a server has now. */
  public void refreshNotificationCount(String serverId) {
    updater.refreshNotificationsCount(context, serverId);
  }

  /** Redraws a bouncer type's networks, whose labels say which ones connect automatically. */
  public void refreshAutoConnect(String backendId) {
    updater.refreshAutoConnectBadges(context, backendId);
  }
}

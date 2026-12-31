package cafe.woden.ircclient.ui.servertree.coordinator;

import java.util.Objects;
import java.util.function.Function;
import javax.swing.tree.DefaultMutableTreeNode;

/** The nodes of one tree that hold a bouncer's networks, below the bouncer's own server node. */
public final class ServerTreeBouncerNetworkGroups {

  private final ServerTreeNetworkGroupManager manager;
  private final ServerTreeNetworkGroupManager.Context context;

  public ServerTreeBouncerNetworkGroups(
      ServerTreeNetworkGroupManager manager,
      Function<String, DefaultMutableTreeNode> serverNode,
      Function<String, DefaultMutableTreeNode> privateMessagesNode) {
    this.manager = Objects.requireNonNull(manager, "manager");
    this.context = ServerTreeNetworkGroupManager.context(serverNode, privateMessagesNode);
  }

  /** Returns the group for this bouncer's networks, or null if the bouncer is not in the tree. */
  public DefaultMutableTreeNode getOrCreate(String backendId, String originServerId) {
    return manager.getOrCreateNetworksGroupNode(context, backendId, originServerId);
  }

  /** Shows the groups of a bouncer again that was removed and added back. */
  public void reattach(String originServerId) {
    manager.reattachGroups(context, originServerId);
  }

  /** Returns the kind of bouncer whose networks this node holds, or null if it is no group. */
  public String backendIdOf(DefaultMutableTreeNode node) {
    return manager.backendIdForNetworksGroupNode(context, node);
  }

  /** Removes the node if it is a group without networks. */
  public void removeIfEmpty(DefaultMutableTreeNode node) {
    manager.removeEmptyGroupIfNeeded(context, node);
  }
}

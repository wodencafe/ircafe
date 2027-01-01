package cafe.woden.ircclient.ui.servertree.coordinator;

import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeKinds;
import cafe.woden.ircclient.ui.servertree.policy.ServerTreeSelectionPersistencePolicy;
import cafe.woden.ircclient.ui.servertree.query.ServerTreeNodeAccess;
import java.util.Objects;
import java.util.function.Function;
import javax.swing.JTree;
import javax.swing.tree.DefaultMutableTreeNode;

/** Tells which target of one tree to select again in the next session. */
public final class ServerTreeLastSelection {

  private final ServerTreeSelectionPersistencePolicy policy;
  private final ServerTreeSelectionPersistencePolicy.Context context;

  /**
   * @param channelListOfNetwork returns the channel list of a Quassel network node, or null for any
   *     other node
   */
  public ServerTreeLastSelection(
      ServerTreeSelectionPersistencePolicy policy,
      ServerTreeSelectionBroadcastCoordinator broadcasts,
      JTree tree,
      ServerTreeNodeAccess nodeAccess,
      ServerTreeNodeKinds nodeKinds,
      Function<DefaultMutableTreeNode, TargetRef> channelListOfNetwork) {
    this.policy = Objects.requireNonNull(policy, "policy");
    Objects.requireNonNull(broadcasts, "broadcasts");
    Objects.requireNonNull(tree, "tree");
    Objects.requireNonNull(nodeAccess, "nodeAccess");
    Objects.requireNonNull(nodeKinds, "nodeKinds");
    this.context =
        ServerTreeSelectionPersistencePolicy.context(
            broadcasts::lastBroadcastSelectionRef,
            nodeAccess::selectedTargetRef,
            () -> (DefaultMutableTreeNode) tree.getLastSelectedPathComponent(),
            nodeKinds::owningServerId,
            nodeKinds::isMonitorGroup,
            nodeKinds::isInterceptorsGroup,
            channelListOfNetwork);
  }

  /** Returns the target opened last, else the one of the selected node; null if there is none. */
  public TargetRef targetToRemember() {
    return policy.selectedTargetForPersistence(context);
  }
}

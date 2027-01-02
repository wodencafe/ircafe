package cafe.woden.ircclient.ui.servertree.mutation;

import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.servertree.policy.ServerTreeTargetNodePolicy;
import cafe.woden.ircclient.ui.servertree.state.ServerTreePrivateMessageOnlineStateStore;
import java.util.Map;
import java.util.Objects;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;

/** Adds labelled nodes for chats and built-in views to one tree. */
public final class ServerTreeTargetLeaves {

  private final ServerTreeEnsureNodeLeafInserter inserter;
  private final ServerTreeEnsureNodeLeafInserter.Context context;
  private final ServerTreeTargetNodePolicy targetNodePolicy;

  public ServerTreeTargetLeaves(
      ServerTreeEnsureNodeLeafInserter inserter,
      ServerTreeTargetNodePolicy targetNodePolicy,
      Map<TargetRef, DefaultMutableTreeNode> leaves,
      DefaultTreeModel model,
      ServerTreePrivateMessageOnlineStateStore privateMessageOnlineStateStore) {
    this.inserter = Objects.requireNonNull(inserter, "inserter");
    this.targetNodePolicy = Objects.requireNonNull(targetNodePolicy, "targetNodePolicy");
    this.context =
        ServerTreeEnsureNodeLeafInserter.context(
            leaves,
            model,
            privateMessageOnlineStateStore,
            targetNodePolicy::isPrivateMessageTarget);
  }

  /** Adds the target as the last child of the parent. A new private chat starts as offline. */
  public void add(DefaultMutableTreeNode parent, TargetRef ref) {
    inserter.insertLeaf(context, parent, ref, targetNodePolicy.leafLabel(ref));
  }
}

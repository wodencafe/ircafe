package cafe.woden.ircclient.ui.servertree.coordinator;

import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.servertree.mutation.ServerTreeTargetNodeRemovalMutator;
import cafe.woden.ircclient.ui.servertree.query.ServerTreeTargetSnapshotProvider;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;

/** Removes chats and interceptors from one tree, together with what was remembered about them. */
public final class ServerTreeTargetRemoval {

  private final Map<TargetRef, DefaultMutableTreeNode> leaves;
  private final DefaultMutableTreeNode root;
  private final DefaultTreeModel model;
  private final ServerTreeTargetSnapshotProvider snapshotProvider;
  private final ServerTreeTargetSnapshotProvider.Context snapshotContext;
  private final ServerTreeTargetRemovalStateCoordinator stateCoordinator;
  private final ServerTreeTargetRemovalStateCoordinator.Context stateContext;
  private final ServerTreeTargetNodeRemovalMutator nodeMutator;
  private final ServerTreeTargetNodeRemovalMutator.Context nodeContext;

  public ServerTreeTargetRemoval(
      ServerTreeTargetSnapshotProvider snapshotProvider,
      ServerTreeTargetRemovalStateCoordinator stateCoordinator,
      ServerTreeTargetRemovalStateCoordinator.Context stateContext,
      ServerTreeTargetNodeRemovalMutator nodeMutator,
      Map<TargetRef, DefaultMutableTreeNode> leaves,
      Set<DefaultMutableTreeNode> typingActivityNodes,
      DefaultTreeModel model) {
    this.leaves = Objects.requireNonNull(leaves, "leaves");
    this.model = Objects.requireNonNull(model, "model");
    this.root = (DefaultMutableTreeNode) model.getRoot();
    this.snapshotProvider = Objects.requireNonNull(snapshotProvider, "snapshotProvider");
    this.snapshotContext = ServerTreeTargetSnapshotProvider.context(leaves, root);
    this.stateCoordinator = Objects.requireNonNull(stateCoordinator, "stateCoordinator");
    this.stateContext = Objects.requireNonNull(stateContext, "stateContext");
    this.nodeMutator = Objects.requireNonNull(nodeMutator, "nodeMutator");
    this.nodeContext = ServerTreeTargetNodeRemovalMutator.context(typingActivityNodes, model);
  }

  /** Removes the target if it is shown. Built-in nodes other than interceptors always stay. */
  public void remove(TargetRef ref) {
    if (ref == null || ref.isStatus()) return;
    if (ref.isUiOnly() && !ref.isInterceptor()) return;

    Set<DefaultMutableTreeNode> nodes =
        new HashSet<>(snapshotProvider.findTreeNodesByTarget(snapshotContext, ref));
    DefaultMutableTreeNode leaf = leaves.remove(ref);
    if (leaf != null) {
      nodes.add(leaf);
    }
    if (nodes.isEmpty()) return;

    stateCoordinator.cleanupForRemovedTarget(stateContext, ref);
    if (!nodeMutator.removeNodes(nodeContext, nodes)) {
      model.reload(root);
    }
  }
}

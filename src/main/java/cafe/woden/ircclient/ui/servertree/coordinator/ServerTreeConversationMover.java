package cafe.woden.ircclient.ui.servertree.coordinator;

import cafe.woden.ircclient.ui.servertree.state.ServerTreeExpansionState;
import java.util.Objects;
import javax.swing.JTree;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;

/**
 * Moves channels and private chats between the groups of one tree without changing what the user
 * sees open.
 */
public final class ServerTreeConversationMover {

  private final JTree tree;
  private final DefaultTreeModel model;
  private final ServerTreeExpansionState expansionState;
  private final ServerTreeSelectionBroadcastCoordinator broadcasts;

  public ServerTreeConversationMover(
      JTree tree,
      DefaultTreeModel model,
      ServerTreeExpansionState expansionState,
      ServerTreeSelectionBroadcastCoordinator broadcasts) {
    this.tree = Objects.requireNonNull(tree, "tree");
    this.model = Objects.requireNonNull(model, "model");
    this.expansionState = Objects.requireNonNull(expansionState, "expansionState");
    this.broadcasts = Objects.requireNonNull(broadcasts, "broadcasts");
  }

  /** Moves all conversations to another group, which also takes over being expanded or selected. */
  public void moveAll(DefaultMutableTreeNode from, DefaultMutableTreeNode to) {
    TreePath fromPath = new TreePath(from.getPath());
    TreePath toPath = new TreePath(to.getPath());
    boolean expanded = tree.isExpanded(fromPath);
    boolean selected = tree.isPathSelected(fromPath);
    broadcasts.withSuppressedSelectionBroadcast(() -> {
      expansionState.keepWhile(() -> {
        while (from.getChildCount() > 0) {
          DefaultMutableTreeNode conversation = (DefaultMutableTreeNode) from.getFirstChild();
          model.removeNodeFromParent(conversation);
          model.insertNodeInto(conversation, to, to.getChildCount());
        }
      });
      if (expanded) tree.expandPath(toPath);
      if (selected) tree.setSelectionPath(toPath);
    });
  }
}

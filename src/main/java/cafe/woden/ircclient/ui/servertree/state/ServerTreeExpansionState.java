package cafe.woden.ircclient.ui.servertree.state;

import java.util.Objects;
import java.util.Set;
import javax.swing.JTree;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;

/** Reads and restores which nodes of one tree are expanded. */
public final class ServerTreeExpansionState {

  private final ServerTreeExpansionStateManager manager;
  private final ServerTreeExpansionStateManager.Context context;

  public ServerTreeExpansionState(
      ServerTreeExpansionStateManager manager,
      JTree tree,
      DefaultMutableTreeNode root,
      DefaultMutableTreeNode ircRoot,
      DefaultMutableTreeNode applicationRoot) {
    this.manager = Objects.requireNonNull(manager, "manager");
    this.context = ServerTreeExpansionStateManager.context(tree, root, ircRoot, applicationRoot);
  }

  public Set<TreePath> expandedPaths() {
    return manager.snapshotExpandedTreePaths(context);
  }

  /** Expands these paths again, finding nodes that were replaced and skipping removed ones. */
  public void restore(Set<TreePath> expandedPaths) {
    manager.restoreExpandedTreePaths(context, expandedPaths);
  }

  public boolean isInTree(TreePath path) {
    return manager.isPathInCurrentTreeModel(context, path);
  }

  /** Returns what to select if there is no server to select. */
  public TreePath defaultSelectionPath() {
    return manager.defaultSelectionPath(context);
  }
}

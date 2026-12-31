package cafe.woden.ircclient.ui.servertree.state;

import java.util.Arrays;
import java.util.Objects;
import java.util.Set;
import javax.swing.JTree;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;

/** Reads and restores which nodes of one tree are expanded or selected. */
public final class ServerTreeExpansionState {

  private final ServerTreeExpansionStateManager manager;
  private final ServerTreeExpansionStateManager.Context context;
  private final JTree tree;

  public ServerTreeExpansionState(
      ServerTreeExpansionStateManager manager,
      JTree tree,
      DefaultMutableTreeNode root,
      DefaultMutableTreeNode ircRoot,
      DefaultMutableTreeNode applicationRoot) {
    this.manager = Objects.requireNonNull(manager, "manager");
    this.context = ServerTreeExpansionStateManager.context(tree, root, ircRoot, applicationRoot);
    this.tree = tree;
  }

  public Set<TreePath> expandedPaths() {
    return manager.snapshotExpandedTreePaths(context);
  }

  /** Expands these paths again, finding nodes that were replaced and skipping removed ones. */
  public void restore(Set<TreePath> expandedPaths) {
    manager.restoreExpandedTreePaths(context, expandedPaths);
  }

  /**
   * Runs a change that moves or reloads nodes, then expands and selects the same nodes again. Nodes
   * that the change removed are skipped.
   */
  public void keepWhile(Runnable change) {
    Set<TreePath> expanded = expandedPaths();
    TreePath[] selected = tree.getSelectionPaths();
    change.run();
    restore(expanded);
    if (selected != null) {
      tree.setSelectionPaths(
          Arrays.stream(selected)
              .map(path -> (DefaultMutableTreeNode) path.getLastPathComponent())
              .filter(node -> node.getRoot() == context.root())
              .map(node -> new TreePath(node.getPath()))
              .toArray(TreePath[]::new));
    }
  }

  public boolean isInTree(TreePath path) {
    return manager.isPathInCurrentTreeModel(context, path);
  }

  /** Returns what to select if there is no server to select. */
  public TreePath defaultSelectionPath() {
    return manager.defaultSelectionPath(context);
  }
}

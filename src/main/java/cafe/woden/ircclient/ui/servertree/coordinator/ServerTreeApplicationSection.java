package cafe.woden.ircclient.ui.servertree.coordinator;

import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeExpansionState;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.JTree;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;

/** Shows or hides the application root of one tree. */
public final class ServerTreeApplicationSection {

  private final ServerTreeApplicationRootVisibilityCoordinator coordinator;
  private final ServerTreeApplicationRootVisibilityCoordinator.Context context;

  /**
   * @param firstServerStatus what to select when a selected application node is hidden; may supply
   *     null if there are no servers
   */
  public ServerTreeApplicationSection(
      ServerTreeApplicationRootVisibilityCoordinator coordinator,
      ServerTreeExpansionState expansionState,
      JTree tree,
      DefaultTreeModel model,
      DefaultMutableTreeNode root,
      DefaultMutableTreeNode applicationRoot,
      BooleanSupplier shown,
      Supplier<TargetRef> selectedTarget,
      Supplier<TargetRef> firstServerStatus,
      Consumer<TargetRef> selectTarget) {
    this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
    this.context =
        ServerTreeApplicationRootVisibilityCoordinator.context(
            shown,
            () -> applicationRoot.getParent() == root,
            root::getChildCount,
            // Reports only this node to the tree; reporting the whole tree would clear the
            // selection.
            index -> model.insertNodeInto(applicationRoot, root, index),
            () -> model.removeNodeFromParent(applicationRoot),
            () -> tree.expandPath(new TreePath(applicationRoot.getPath())),
            selectedTarget,
            firstServerStatus,
            selectTarget,
            () -> tree.setSelectionPath(expansionState.defaultSelectionPath()));
  }

  /** Shows or hides the section to match its setting. */
  public void update() {
    coordinator.syncApplicationRootVisibility(context);
  }
}

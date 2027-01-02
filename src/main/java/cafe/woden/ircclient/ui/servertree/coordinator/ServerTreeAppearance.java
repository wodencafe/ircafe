package cafe.woden.ircclient.ui.servertree.coordinator;

import cafe.woden.ircclient.ui.servertree.state.ServerTreeExpansionState;
import java.util.Objects;
import javax.swing.JTree;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;

/** Redraws one tree after its theme, font or display settings change. */
public final class ServerTreeAppearance {

  private final ServerTreeUiRefreshCoordinator refreshCoordinator;
  private final ServerTreeUiRefreshCoordinator.Context context;
  private final ServerTreeSelectionBroadcastCoordinator selectionBroadcasts;

  public ServerTreeAppearance(
      ServerTreeUiRefreshCoordinator refreshCoordinator,
      ServerTreeSelectionBroadcastCoordinator selectionBroadcasts,
      ServerTreeExpansionState expansionState,
      JTree tree,
      DefaultTreeModel model,
      DefaultMutableTreeNode root,
      DefaultTreeCellRenderer cellRenderer) {
    this.refreshCoordinator = Objects.requireNonNull(refreshCoordinator, "refreshCoordinator");
    this.selectionBroadcasts = Objects.requireNonNull(selectionBroadcasts, "selectionBroadcasts");
    this.context =
        ServerTreeUiRefreshCoordinator.context(
            tree,
            model,
            root,
            cellRenderer,
            expansionState::expandedPaths,
            expansionState::restore);
  }

  /** Measures and draws every row again, keeping what is expanded and selected. */
  public void refresh() {
    // The selected target stays the same, so nothing needs to react to it being selected again.
    selectionBroadcasts.withSuppressedSelectionBroadcast(
        () -> refreshCoordinator.refreshTreeLayoutAfterUiChange(context));
  }
}

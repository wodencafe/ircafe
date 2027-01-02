package cafe.woden.ircclient.ui.servertree.coordinator;

import cafe.woden.ircclient.config.api.ServerEntry;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.servertree.model.ServerNodes;
import cafe.woden.ircclient.ui.servertree.query.ServerTreeNodeAccess;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeBouncerServers;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeExpansionState;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import javax.swing.JTree;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;

/** Keeps the servers shown in one tree in step with the configured servers and networks. */
public final class ServerTreeServerList {

  private final ServerTreeServerCatalogSynchronizer synchronizer;
  private final ServerTreeServerCatalogSynchronizer.Context context;

  public ServerTreeServerList(
      ServerTreeServerCatalogSynchronizer synchronizer,
      JTree tree,
      DefaultTreeModel model,
      Map<String, ServerNodes> servers,
      Map<TargetRef, DefaultMutableTreeNode> leaves,
      Map<String, String> serverDisplayNames,
      Set<String> ephemeralServerIds,
      ServerTreeBouncerServers bouncerServers,
      ServerTreeStatusLabels statusLabels,
      ServerTreeStartupSelection startupSelection,
      ServerTreeNodeAccess nodeAccess,
      ServerTreeExpansionState expansionState,
      Runnable reloadTree,
      Consumer<String> addServerRoot,
      Consumer<String> removeServerRoot,
      Consumer<TargetRef> selectTarget) {
    this.synchronizer = Objects.requireNonNull(synchronizer, "synchronizer");
    this.context =
        ServerTreeServerCatalogSynchronizer.context(
            tree,
            servers,
            leaves,
            serverDisplayNames,
            ephemeralServerIds,
            bouncerServers,
            model,
            reloadTree,
            startupSelection::isCompleted,
            startupSelection::markCompleted,
            nodeAccess::selectedTargetRef,
            addServerRoot,
            removeServerRoot,
            statusLabels::replaceControlServers,
            nodeAccess::hasValidTreeSelection,
            selectTarget,
            startupSelection::firstServerId,
            startupSelection::selectForServer,
            expansionState::defaultSelectionPath);
  }

  /**
   * Adds, removes and renames servers to match the list. If the selected node goes away with its
   * server, another one is selected in a later event.
   */
  public void update(List<ServerEntry> latest) {
    synchronizer.syncServers(context, latest);
  }
}

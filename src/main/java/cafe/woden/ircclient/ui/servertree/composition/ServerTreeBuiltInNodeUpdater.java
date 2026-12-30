package cafe.woden.ircclient.ui.servertree.composition;

import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.servertree.ServerTreeConventions;
import cafe.woden.ircclient.ui.servertree.coordinator.ServerTreeServerLeafVisibilityCoordinator;
import cafe.woden.ircclient.ui.servertree.coordinator.ServerTreeUiLeafVisibilitySynchronizer;
import cafe.woden.ircclient.ui.servertree.model.ServerNodes;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeClassifier;
import cafe.woden.ircclient.ui.servertree.mutation.ServerTreeNodeVisibilityMutator;
import cafe.woden.ircclient.ui.servertree.query.ServerTreeNodeAccess;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.swing.JTree;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;

/** Shows, hides and orders the built-in nodes of one tree to match its settings. */
public final class ServerTreeBuiltInNodeUpdater {

  private static final UiMessages MESSAGES = UiMessages.bundledDefaults();

  private final ServerTreeServerLeafVisibilityCoordinator serverUpdater;
  private final ServerTreeServerLeafVisibilityCoordinator.Context serverUpdaterContext;
  private final ServerTreeUiLeafVisibilitySynchronizer treeUpdater;
  private final ServerTreeUiLeafVisibilitySynchronizer.Context treeUpdaterContext;

  /**
   * @param selectFallbackForServer selects something else on a server whose selected node was
   *     hidden
   */
  public ServerTreeBuiltInNodeUpdater(
      ServerTreeServerLeafVisibilityCoordinator serverUpdater,
      ServerTreeUiLeafVisibilitySynchronizer treeUpdater,
      ServerTreeBuiltInNodes builtInNodes,
      Map<String, ServerNodes> servers,
      Map<TargetRef, DefaultMutableTreeNode> leaves,
      DefaultTreeModel model,
      Set<DefaultMutableTreeNode> typingActivityNodes,
      JTree tree,
      ServerTreeNodeAccess nodeAccess,
      ServerTreeNodeClassifier classifier,
      ServerTreeNodeClassifier.Context classifierContext,
      Function<String, String> statusLabelForServer,
      Predicate<String> isQuasselServer,
      BooleanSupplier dccTransfersShown,
      Consumer<String> selectFallbackForServer) {
    this.serverUpdater = Objects.requireNonNull(serverUpdater, "serverUpdater");
    this.treeUpdater = Objects.requireNonNull(treeUpdater, "treeUpdater");
    this.serverUpdaterContext =
        ServerTreeServerLeafVisibilityCoordinator.context(
            MESSAGES.text("serverTree.node.channelList"),
            MESSAGES.text("serverTree.node.filters"),
            MESSAGES.text("serverTree.node.ignores"),
            MESSAGES.text("serverTree.node.dccTransfers"),
            MESSAGES.text("serverTree.node.notifications"),
            MESSAGES.text("serverTree.node.logViewer"),
            new ServerTreeNodeVisibilityMutator(model, leaves, typingActivityNodes),
            ServerTreeConventions::normalizeServerId,
            servers::get,
            builtInNodes::visibility,
            builtInNodes::layout,
            builtInNodes::rootSiblingOrder,
            builtInNodes::applyLayout,
            builtInNodes::applyRootSiblingOrder,
            statusLabelForServer,
            isQuasselServer,
            dccTransfersShown,
            leaves::get);
    this.treeUpdaterContext =
        ServerTreeUiLeafVisibilitySynchronizer.context(
            nodeAccess::selectedTargetRef,
            () -> (DefaultMutableTreeNode) tree.getLastSelectedPathComponent(),
            node -> classifier.isMonitorGroupNode(classifierContext, node),
            node -> classifier.isInterceptorsGroupNode(classifierContext, node),
            node -> classifier.owningServerIdForNode(classifierContext, node),
            () -> List.copyOf(servers.keySet()),
            this::updateServer,
            serverId -> builtInNodes.visibility(serverId).server(),
            serverId -> builtInNodes.visibility(serverId).notifications(),
            serverId -> builtInNodes.visibility(serverId).logViewer(),
            serverId -> builtInNodes.visibility(serverId).monitor(),
            serverId -> builtInNodes.visibility(serverId).interceptors(),
            dccTransfersShown,
            selectFallbackForServer);
  }

  /** Updates every server, and selects something else if the selected node was hidden. */
  public void updateAll() {
    treeUpdater.syncUiLeafVisibility(treeUpdaterContext);
  }

  /** Updates one server, leaving the selection alone. */
  public void updateServer(String serverId) {
    serverUpdater.syncUiLeafVisibilityForServer(serverUpdaterContext, serverId);
  }
}

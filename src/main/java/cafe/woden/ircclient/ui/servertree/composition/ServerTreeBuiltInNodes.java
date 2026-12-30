package cafe.woden.ircclient.ui.servertree.composition;

import cafe.woden.ircclient.config.api.ServerTreeBuiltInVisibilityConfigPort;
import cafe.woden.ircclient.config.api.ServerTreeLayoutConfigPort.ServerTreeBuiltInLayout;
import cafe.woden.ircclient.config.api.ServerTreeLayoutConfigPort.ServerTreeBuiltInLayoutNode;
import cafe.woden.ircclient.config.api.ServerTreeLayoutConfigPort.ServerTreeRootSiblingNode;
import cafe.woden.ircclient.config.api.ServerTreeLayoutConfigPort.ServerTreeRootSiblingOrder;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.servertree.ServerTreeConventions;
import cafe.woden.ircclient.ui.servertree.layout.ServerTreeBuiltInLayoutOrchestrator;
import cafe.woden.ircclient.ui.servertree.layout.ServerTreeBuiltInLayoutVisibilityFacade;
import cafe.woden.ircclient.ui.servertree.layout.ServerTreeLayoutPersistenceCoordinator;
import cafe.woden.ircclient.ui.servertree.model.ServerBuiltInNodesVisibility;
import cafe.woden.ircclient.ui.servertree.model.ServerNodes;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeClassifier;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeBuiltInVisibilityCoordinator;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeBuiltInVisibilitySettings;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeNodeVisibilityApi.BooleanPropertyChangePublisher;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;

/**
 * Which built-in nodes (server, notifications, log viewer and so on) each server of one tree shows,
 * and in what order.
 */
public final class ServerTreeBuiltInNodes {

  private final ServerTreeBuiltInLayoutVisibilityFacade facade;
  private final ServerTreeBuiltInLayoutVisibilityFacade.Context context;

  /**
   * @param visibilityConfig may be null; then visibility is not remembered
   * @param visibilityChanged shows or hides the nodes in the tree to match the new settings
   */
  public ServerTreeBuiltInNodes(
      ServerTreeCompositionAssembler assembler,
      ServerTreeBuiltInLayoutVisibilityFacade facade,
      ServerTreeBuiltInVisibilityConfigPort visibilityConfig,
      Map<String, ServerNodes> servers,
      Map<TargetRef, DefaultMutableTreeNode> leaves,
      DefaultTreeModel model,
      ServerTreeNodeClassifier classifier,
      ServerTreeNodeClassifier.Context classifierContext,
      Function<DefaultMutableTreeNode, TargetRef> targetRefForNode,
      Runnable visibilityChanged) {
    this.facade = Objects.requireNonNull(facade, "facade");
    ServerTreeLayoutCollaborators collaborators =
        assembler.createLayoutCollaborators(
            visibilityConfig,
            ServerTreeBuiltInVisibilityCoordinator.context(
                ServerTreeConventions::normalizeServerId, servers::keySet, visibilityChanged),
            ServerTreeLayoutPersistenceCoordinator.context(
                this::rootSiblingKindOf,
                this::layoutKindOf,
                this::rootSiblingOrder,
                this::layout,
                this::rememberRootSiblingOrder,
                this::rememberLayout),
            ServerTreeBuiltInLayoutOrchestrator.context(
                ServerTreeConventions::normalizeServerId,
                serverId -> servers.get(ServerTreeConventions.normalizeServerId(serverId)),
                leaves::get,
                this::visibility,
                this::rootSiblingKindOf,
                model::nodeStructureChanged));
    this.context =
        ServerTreeBuiltInLayoutVisibilityFacade.context(
            collaborators.builtInVisibilityCoordinator(),
            collaborators.builtInLayoutCoordinator(),
            collaborators.rootSiblingOrderCoordinator(),
            collaborators.builtInLayoutOrchestrator(),
            node -> classifier.isMonitorGroupNode(classifierContext, node),
            node -> classifier.isInterceptorsGroupNode(classifierContext, node),
            node -> classifier.isOtherGroupNode(classifierContext, node),
            node -> classifier.isPrivateMessagesGroupNode(classifierContext, node),
            targetRefForNode);
  }

  public void loadRememberedVisibility() {
    facade.loadPersistedBuiltInNodesVisibility(context);
  }

  public ServerBuiltInNodesVisibility visibility(String serverId) {
    return facade.builtInNodesVisibility(context, serverId);
  }

  /** Returns access to the visibility for the settings that change it. */
  public ServerTreeBuiltInVisibilitySettings.Context visibilitySettingsContext(
      BooleanPropertyChangePublisher propertyChanges) {
    Objects.requireNonNull(propertyChanges, "propertyChanges");
    return new ServerTreeBuiltInVisibilitySettings.Context() {
      @Override
      public String normalizeServerId(String serverId) {
        return ServerTreeConventions.normalizeServerId(serverId);
      }

      @Override
      public ServerBuiltInNodesVisibility defaultVisibility() {
        return facade.defaultVisibility(context);
      }

      @Override
      public void setDefaultVisibility(ServerBuiltInNodesVisibility next) {
        facade.setDefaultVisibility(context, next);
      }

      @Override
      public ServerBuiltInNodesVisibility visibilityForServer(String serverId) {
        return visibility(serverId);
      }

      @Override
      public void applyVisibilityForServer(
          String serverId, ServerBuiltInNodesVisibility next, boolean persist, boolean syncUi) {
        facade.applyBuiltInNodesVisibilityForServer(context, serverId, next, persist, syncUi);
      }

      @Override
      public void applyVisibilityGlobally(UnaryOperator<ServerBuiltInNodesVisibility> mutator) {
        facade.applyBuiltInNodesVisibilityGlobally(context, mutator);
      }

      @Override
      public void firePropertyChange(String propertyName, boolean oldValue, boolean newValue) {
        propertyChanges.firePropertyChange(propertyName, oldValue, newValue);
      }
    };
  }

  /** Returns which built-in nodes are directly below the server and which are in "Other". */
  public ServerTreeBuiltInLayout layout(String serverId) {
    return facade.builtInLayout(context, serverId);
  }

  public void applyLayout(ServerNodes serverNodes, ServerTreeBuiltInLayout layout) {
    facade.applyBuiltInLayoutToTree(context, serverNodes, layout);
  }

  /** Remembers the layout the user made by moving nodes. */
  public void rememberLayoutFromTree(String serverId) {
    facade.persistBuiltInLayoutFromTree(context, serverId);
  }

  /** Returns the order of the nodes and groups directly below the server. */
  public ServerTreeRootSiblingOrder rootSiblingOrder(String serverId) {
    return facade.rootSiblingOrder(context, serverId);
  }

  public void applyRootSiblingOrder(ServerNodes serverNodes, ServerTreeRootSiblingOrder order) {
    facade.applyRootSiblingOrderToTree(context, serverNodes, order);
  }

  /** Remembers the order the user made by moving nodes. */
  public void rememberRootSiblingOrderFromTree(String serverId) {
    facade.persistRootSiblingOrderFromTree(context, serverId);
  }

  public ServerTreeBuiltInLayoutNode layoutKindOf(TargetRef ref) {
    return facade.builtInLayoutNodeKindForRef(ref);
  }

  public ServerTreeBuiltInLayoutNode layoutKindOf(DefaultMutableTreeNode node) {
    return facade.builtInLayoutNodeKindForNode(context, node);
  }

  public ServerTreeRootSiblingNode rootSiblingKindOf(DefaultMutableTreeNode node) {
    return facade.rootSiblingNodeKindForNode(context, node);
  }

  /** Returns where a built-in node dropped at {@code desiredIndex} below the server may go. */
  public int rootInsertIndex(ServerNodes serverNodes, int desiredIndex) {
    return facade.rootBuiltInInsertIndex(context, serverNodes, desiredIndex);
  }

  private void rememberLayout(String serverId, ServerTreeBuiltInLayout layout) {
    facade.rememberBuiltInLayout(context, serverId, layout);
  }

  private void rememberRootSiblingOrder(String serverId, ServerTreeRootSiblingOrder order) {
    facade.rememberRootSiblingOrder(context, serverId, order);
  }
}

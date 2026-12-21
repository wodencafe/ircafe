package cafe.woden.ircclient.ui.servertree.coordinator;

import cafe.woden.ircclient.config.api.ServerCatalogPort;
import cafe.woden.ircclient.config.api.ServerTreeLayoutConfigPort.ServerTreeBuiltInLayout;
import cafe.woden.ircclient.config.api.ServerTreeLayoutConfigPort.ServerTreeBuiltInLayoutNode;
import cafe.woden.ircclient.config.api.ServerTreeLayoutConfigPort.ServerTreeRootSiblingOrder;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.servertree.model.ServerBuiltInNodesVisibility;
import cafe.woden.ircclient.ui.servertree.model.ServerNodes;
import cafe.woden.ircclient.ui.servertree.mutation.ServerTreeEnsureNodeLeafInserter;
import cafe.woden.ircclient.ui.servertree.mutation.ServerTreeTargetNodeRemovalMutator;
import cafe.woden.ircclient.ui.servertree.policy.ServerTreeTargetNodePolicy;
import cafe.woden.ircclient.ui.servertree.query.ServerTreeTargetSnapshotProvider;
import cafe.woden.ircclient.ui.servertree.resolver.ServerTreeEnsureNodeParentResolver;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.swing.tree.DefaultMutableTreeNode;

/**
 * Coordinates adding/removing server tree targets while delegating persistence/layout details via
 * context collaborators.
 */
public final class ServerTreeTargetLifecycleCoordinator {

  public interface Context {
    boolean applicationRootVisible();

    void setApplicationRootVisible(boolean visible);

    String applicationLeafLabel(TargetRef ref);

    void addApplicationLeaf(TargetRef ref, String label);

    void nodeStructureChangedForApplicationRoot();

    boolean dccTransfersNodesVisible();

    void setDccTransfersNodesVisible(boolean visible);

    ServerBuiltInNodesVisibility builtInNodesVisibility(String serverId);

    ServerNodes addServerRoot(String serverId);

    ServerTreeBuiltInLayoutNode builtInLayoutNodeKindForRef(TargetRef ref);

    ServerTreeBuiltInLayout builtInLayout(String serverId);

    ServerTreeRootSiblingOrder rootSiblingOrder(String serverId);

    DefaultMutableTreeNode backendSpecificParent(TargetRef ref, ServerNodes serverNodes);

    DefaultMutableTreeNode ensureChannelListNode(ServerNodes serverNodes);

    void applyBuiltInLayoutToTree(ServerNodes serverNodes, ServerTreeBuiltInLayout layout);

    void applyRootSiblingOrderToTree(ServerNodes serverNodes, ServerTreeRootSiblingOrder order);

    void persistBuiltInLayoutFromTree(String serverId);

    boolean isPrivateMessageTarget(TargetRef ref);

    boolean shouldPersistPrivateMessageList();

    void rememberPrivateMessageTarget(String serverId, String target);

    void ensureChannelKnownInConfig(TargetRef ref);

    void sortChannelsUnderChannelList(String serverId);

    void emitManagedChannelsChanged(String serverId);

    String normalizeServerId(String serverId);

    void expandPath(DefaultMutableTreeNode parentNode);

    void reloadRoot();
  }

  public static Context context(
      Supplier<Boolean> applicationRootVisible,
      Consumer<Boolean> setApplicationRootVisible,
      Function<TargetRef, String> applicationLeafLabel,
      BiConsumer<TargetRef, String> addApplicationLeaf,
      Runnable nodeStructureChangedForApplicationRoot,
      Supplier<Boolean> dccTransfersNodesVisible,
      Consumer<Boolean> setDccTransfersNodesVisible,
      Function<String, ServerBuiltInNodesVisibility> builtInNodesVisibility,
      Function<String, ServerNodes> addServerRoot,
      Function<TargetRef, ServerTreeBuiltInLayoutNode> builtInLayoutNodeKindForRef,
      Function<String, ServerTreeBuiltInLayout> builtInLayout,
      Function<String, ServerTreeRootSiblingOrder> rootSiblingOrder,
      BiFunction<TargetRef, ServerNodes, DefaultMutableTreeNode> backendSpecificParent,
      Function<ServerNodes, DefaultMutableTreeNode> ensureChannelListNode,
      BiConsumer<ServerNodes, ServerTreeBuiltInLayout> applyBuiltInLayoutToTree,
      BiConsumer<ServerNodes, ServerTreeRootSiblingOrder> applyRootSiblingOrderToTree,
      Consumer<String> persistBuiltInLayoutFromTree,
      Predicate<TargetRef> isPrivateMessageTarget,
      Supplier<Boolean> shouldPersistPrivateMessageList,
      BiConsumer<String, String> rememberPrivateMessageTarget,
      Consumer<TargetRef> ensureChannelKnownInConfig,
      Consumer<String> sortChannelsUnderChannelList,
      Consumer<String> emitManagedChannelsChanged,
      Function<String, String> normalizeServerId,
      Consumer<DefaultMutableTreeNode> expandPath,
      Runnable reloadRoot) {
    Objects.requireNonNull(applicationRootVisible, "applicationRootVisible");
    Objects.requireNonNull(setApplicationRootVisible, "setApplicationRootVisible");
    Objects.requireNonNull(applicationLeafLabel, "applicationLeafLabel");
    Objects.requireNonNull(addApplicationLeaf, "addApplicationLeaf");
    Objects.requireNonNull(
        nodeStructureChangedForApplicationRoot, "nodeStructureChangedForApplicationRoot");
    Objects.requireNonNull(dccTransfersNodesVisible, "dccTransfersNodesVisible");
    Objects.requireNonNull(setDccTransfersNodesVisible, "setDccTransfersNodesVisible");
    Objects.requireNonNull(builtInNodesVisibility, "builtInNodesVisibility");
    Objects.requireNonNull(addServerRoot, "addServerRoot");
    Objects.requireNonNull(builtInLayoutNodeKindForRef, "builtInLayoutNodeKindForRef");
    Objects.requireNonNull(builtInLayout, "builtInLayout");
    Objects.requireNonNull(rootSiblingOrder, "rootSiblingOrder");
    Objects.requireNonNull(backendSpecificParent, "backendSpecificParent");
    Objects.requireNonNull(ensureChannelListNode, "ensureChannelListNode");
    Objects.requireNonNull(applyBuiltInLayoutToTree, "applyBuiltInLayoutToTree");
    Objects.requireNonNull(applyRootSiblingOrderToTree, "applyRootSiblingOrderToTree");
    Objects.requireNonNull(persistBuiltInLayoutFromTree, "persistBuiltInLayoutFromTree");
    Objects.requireNonNull(isPrivateMessageTarget, "isPrivateMessageTarget");
    Objects.requireNonNull(shouldPersistPrivateMessageList, "shouldPersistPrivateMessageList");
    Objects.requireNonNull(rememberPrivateMessageTarget, "rememberPrivateMessageTarget");
    Objects.requireNonNull(ensureChannelKnownInConfig, "ensureChannelKnownInConfig");
    Objects.requireNonNull(sortChannelsUnderChannelList, "sortChannelsUnderChannelList");
    Objects.requireNonNull(emitManagedChannelsChanged, "emitManagedChannelsChanged");
    Objects.requireNonNull(normalizeServerId, "normalizeServerId");
    Objects.requireNonNull(expandPath, "expandPath");
    Objects.requireNonNull(reloadRoot, "reloadRoot");
    return new Context() {
      @Override
      public boolean applicationRootVisible() {
        return applicationRootVisible.get();
      }

      @Override
      public void setApplicationRootVisible(boolean visible) {
        setApplicationRootVisible.accept(visible);
      }

      @Override
      public String applicationLeafLabel(TargetRef ref) {
        return applicationLeafLabel.apply(ref);
      }

      @Override
      public void addApplicationLeaf(TargetRef ref, String label) {
        addApplicationLeaf.accept(ref, label);
      }

      @Override
      public void nodeStructureChangedForApplicationRoot() {
        nodeStructureChangedForApplicationRoot.run();
      }

      @Override
      public boolean dccTransfersNodesVisible() {
        return dccTransfersNodesVisible.get();
      }

      @Override
      public void setDccTransfersNodesVisible(boolean visible) {
        setDccTransfersNodesVisible.accept(visible);
      }

      @Override
      public ServerBuiltInNodesVisibility builtInNodesVisibility(String serverId) {
        return builtInNodesVisibility.apply(serverId);
      }

      @Override
      public ServerNodes addServerRoot(String serverId) {
        return addServerRoot.apply(serverId);
      }

      @Override
      public ServerTreeBuiltInLayoutNode builtInLayoutNodeKindForRef(TargetRef ref) {
        return builtInLayoutNodeKindForRef.apply(ref);
      }

      @Override
      public ServerTreeBuiltInLayout builtInLayout(String serverId) {
        return builtInLayout.apply(serverId);
      }

      @Override
      public ServerTreeRootSiblingOrder rootSiblingOrder(String serverId) {
        return rootSiblingOrder.apply(serverId);
      }

      @Override
      public DefaultMutableTreeNode backendSpecificParent(TargetRef ref, ServerNodes serverNodes) {
        return backendSpecificParent.apply(ref, serverNodes);
      }

      @Override
      public DefaultMutableTreeNode ensureChannelListNode(ServerNodes serverNodes) {
        return ensureChannelListNode.apply(serverNodes);
      }

      @Override
      public void applyBuiltInLayoutToTree(
          ServerNodes serverNodes, ServerTreeBuiltInLayout layout) {
        applyBuiltInLayoutToTree.accept(serverNodes, layout);
      }

      @Override
      public void applyRootSiblingOrderToTree(
          ServerNodes serverNodes, ServerTreeRootSiblingOrder order) {
        applyRootSiblingOrderToTree.accept(serverNodes, order);
      }

      @Override
      public void persistBuiltInLayoutFromTree(String serverId) {
        persistBuiltInLayoutFromTree.accept(serverId);
      }

      @Override
      public boolean isPrivateMessageTarget(TargetRef ref) {
        return isPrivateMessageTarget.test(ref);
      }

      @Override
      public boolean shouldPersistPrivateMessageList() {
        return shouldPersistPrivateMessageList.get();
      }

      @Override
      public void rememberPrivateMessageTarget(String serverId, String target) {
        rememberPrivateMessageTarget.accept(serverId, target);
      }

      @Override
      public void ensureChannelKnownInConfig(TargetRef ref) {
        ensureChannelKnownInConfig.accept(ref);
      }

      @Override
      public void sortChannelsUnderChannelList(String serverId) {
        sortChannelsUnderChannelList.accept(serverId);
      }

      @Override
      public void emitManagedChannelsChanged(String serverId) {
        emitManagedChannelsChanged.accept(serverId);
      }

      @Override
      public String normalizeServerId(String serverId) {
        return normalizeServerId.apply(serverId);
      }

      @Override
      public void expandPath(DefaultMutableTreeNode parentNode) {
        expandPath.accept(parentNode);
      }

      @Override
      public void reloadRoot() {
        reloadRoot.run();
      }
    };
  }

  private final Map<String, ServerNodes> servers;
  private final Map<TargetRef, DefaultMutableTreeNode> leaves;
  private final ServerCatalogPort serverCatalog;
  private final ServerTreeEnsureNodeParentResolver ensureNodeParentResolver;
  private final ServerTreeEnsureNodeLeafInserter ensureNodeLeafInserter;
  private final ServerTreeEnsureNodeLeafInserter.Context ensureNodeLeafInserterContext;
  private final ServerTreeTargetNodePolicy targetNodePolicy;
  private final ServerTreeTargetSnapshotProvider targetSnapshotProvider;
  private final ServerTreeTargetSnapshotProvider.Context targetSnapshotProviderContext;
  private final ServerTreeTargetRemovalStateCoordinator targetRemovalStateCoordinator;
  private final ServerTreeTargetRemovalStateCoordinator.Context
      targetRemovalStateCoordinatorContext;
  private final ServerTreeTargetNodeRemovalMutator targetNodeRemovalMutator;
  private final ServerTreeTargetNodeRemovalMutator.Context targetNodeRemovalMutatorContext;
  private final Context context;

  public ServerTreeTargetLifecycleCoordinator(
      Map<String, ServerNodes> servers,
      Map<TargetRef, DefaultMutableTreeNode> leaves,
      ServerCatalogPort serverCatalog,
      ServerTreeEnsureNodeParentResolver ensureNodeParentResolver,
      ServerTreeEnsureNodeLeafInserter ensureNodeLeafInserter,
      ServerTreeEnsureNodeLeafInserter.Context ensureNodeLeafInserterContext,
      ServerTreeTargetNodePolicy targetNodePolicy,
      ServerTreeTargetSnapshotProvider targetSnapshotProvider,
      ServerTreeTargetSnapshotProvider.Context targetSnapshotProviderContext,
      ServerTreeTargetRemovalStateCoordinator targetRemovalStateCoordinator,
      ServerTreeTargetRemovalStateCoordinator.Context targetRemovalStateCoordinatorContext,
      ServerTreeTargetNodeRemovalMutator targetNodeRemovalMutator,
      ServerTreeTargetNodeRemovalMutator.Context targetNodeRemovalMutatorContext,
      Context context) {
    this.servers = Objects.requireNonNull(servers, "servers");
    this.leaves = Objects.requireNonNull(leaves, "leaves");
    this.serverCatalog = serverCatalog;
    this.ensureNodeParentResolver =
        Objects.requireNonNull(ensureNodeParentResolver, "ensureNodeParentResolver");
    this.ensureNodeLeafInserter =
        Objects.requireNonNull(ensureNodeLeafInserter, "ensureNodeLeafInserter");
    this.ensureNodeLeafInserterContext =
        Objects.requireNonNull(ensureNodeLeafInserterContext, "ensureNodeLeafInserterContext");
    this.targetNodePolicy = Objects.requireNonNull(targetNodePolicy, "targetNodePolicy");
    this.targetSnapshotProvider =
        Objects.requireNonNull(targetSnapshotProvider, "targetSnapshotProvider");
    this.targetSnapshotProviderContext =
        Objects.requireNonNull(targetSnapshotProviderContext, "targetSnapshotProviderContext");
    this.targetRemovalStateCoordinator =
        Objects.requireNonNull(targetRemovalStateCoordinator, "targetRemovalStateCoordinator");
    this.targetRemovalStateCoordinatorContext =
        Objects.requireNonNull(
            targetRemovalStateCoordinatorContext, "targetRemovalStateCoordinatorContext");
    this.targetNodeRemovalMutator =
        Objects.requireNonNull(targetNodeRemovalMutator, "targetNodeRemovalMutator");
    this.targetNodeRemovalMutatorContext =
        Objects.requireNonNull(targetNodeRemovalMutatorContext, "targetNodeRemovalMutatorContext");
    this.context = Objects.requireNonNull(context, "context");
  }

  public void ensureNode(TargetRef ref) {
    Objects.requireNonNull(ref, "ref");
    if (ref.isApplicationUi()) {
      ensureApplicationLeaf(ref);
      return;
    }
    if (ref.isDccTransfers() && !context.dccTransfersNodesVisible()) {
      context.setDccTransfersNodesVisible(true);
    }
    if (ref.isMonitorGroup() || ref.isInterceptorsGroup()) {
      ensureServerForBuiltInGroup(ref);
      return;
    }

    ServerBuiltInNodesVisibility vis = context.builtInNodesVisibility(ref.serverId());
    if (ref.isStatus() && !vis.server()) return;
    if (ref.isNotifications() && !vis.notifications()) return;
    if (ref.isLogViewer() && !vis.logViewer()) return;
    if (ref.isMonitorGroup() && !vis.monitor()) return;
    if ((ref.isInterceptorsGroup() || ref.isInterceptor()) && !vis.interceptors()) return;
    if (leaves.containsKey(ref)) return;

    String serverId = ref.serverId();
    ServerNodes sn = servers.get(serverId);
    if (sn == null) {
      if (!canCreateMissingServerRoot(serverId)) {
        return;
      }
      sn = context.addServerRoot(serverId);
      if (sn == null) return;
    }

    ServerTreeBuiltInLayoutNode builtInKind = context.builtInLayoutNodeKindForRef(ref);
    ServerTreeBuiltInLayout layout = context.builtInLayout(serverId);
    ServerNodes resolvedServerNodes = sn;
    DefaultMutableTreeNode parent = context.backendSpecificParent(ref, resolvedServerNodes);
    if (leaves.containsKey(ref)) {
      if (parent != null) {
        context.expandPath(parent);
      }
      return;
    }
    if (parent == null) {
      parent =
          ensureNodeParentResolver.resolveParent(
              ref,
              new ServerTreeEnsureNodeParentResolver.ParentNodes(
                  resolvedServerNodes.serverNode,
                  resolvedServerNodes.pmNode,
                  resolvedServerNodes.otherNode,
                  resolvedServerNodes.monitorNode,
                  resolvedServerNodes.interceptorsNode),
              builtInKind,
              layout,
              () -> context.ensureChannelListNode(resolvedServerNodes));
    }

    String leafLabel = targetNodePolicy.leafLabel(ref);
    ensureNodeLeafInserter.insertLeaf(ensureNodeLeafInserterContext, parent, ref, leafLabel);
    if (context.isPrivateMessageTarget(ref) && context.shouldPersistPrivateMessageList()) {
      context.rememberPrivateMessageTarget(serverId, ref.target());
    }
    if (builtInKind != null) {
      context.applyBuiltInLayoutToTree(sn, context.builtInLayout(serverId));
      context.applyRootSiblingOrderToTree(sn, context.rootSiblingOrder(serverId));
      context.persistBuiltInLayoutFromTree(serverId);
    }
    if (ref.isChannel()) {
      String sid = context.normalizeServerId(serverId);
      if (!sid.isEmpty()) {
        context.ensureChannelKnownInConfig(ref);
        context.sortChannelsUnderChannelList(sid);
        context.emitManagedChannelsChanged(sid);
      }
    }
    context.expandPath(parent);
  }

  public void removeTarget(TargetRef ref) {
    if (ref == null || ref.isStatus()) return;
    if (ref.isUiOnly() && !ref.isInterceptor()) return;

    DefaultMutableTreeNode mappedNode = leaves.remove(ref);
    Set<DefaultMutableTreeNode> nodesToRemove = new HashSet<>();
    if (mappedNode != null) {
      nodesToRemove.add(mappedNode);
    }
    nodesToRemove.addAll(
        targetSnapshotProvider.findTreeNodesByTarget(targetSnapshotProviderContext, ref));
    if (nodesToRemove.isEmpty()) return;

    targetRemovalStateCoordinator.cleanupForRemovedTarget(
        targetRemovalStateCoordinatorContext, ref);
    boolean removedAny =
        targetNodeRemovalMutator.removeNodes(targetNodeRemovalMutatorContext, nodesToRemove);
    if (!removedAny) {
      context.reloadRoot();
    }
  }

  private void ensureApplicationLeaf(TargetRef ref) {
    if (!context.applicationRootVisible()) {
      context.setApplicationRootVisible(true);
    }
    if (leaves.containsKey(ref)) return;
    context.addApplicationLeaf(ref, context.applicationLeafLabel(ref));
    context.nodeStructureChangedForApplicationRoot();
  }

  private void ensureServerForBuiltInGroup(TargetRef ref) {
    String serverId = Objects.toString(ref.serverId(), "").trim();
    if (serverId.isEmpty()) return;
    if (servers.containsKey(serverId)) return;
    if (canCreateMissingServerRoot(serverId)) {
      context.addServerRoot(serverId);
    }
  }

  private boolean canCreateMissingServerRoot(String serverId) {
    return serverCatalog == null || serverCatalog.containsId(serverId) || servers.isEmpty();
  }
}

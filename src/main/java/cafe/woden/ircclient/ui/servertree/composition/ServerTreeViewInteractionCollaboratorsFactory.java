package cafe.woden.ircclient.ui.servertree.composition;

import cafe.woden.ircclient.bouncer.api.BouncerAutoConnectStore;
import cafe.woden.ircclient.config.api.ServerAutoConnectRuntimeConfigPort;
import cafe.woden.ircclient.config.api.ServerCatalogPort;
import cafe.woden.ircclient.config.api.ServerEntry;
import cafe.woden.ircclient.interceptors.api.InterceptorScope;
import cafe.woden.ircclient.interceptors.api.InterceptorStorePort;
import cafe.woden.ircclient.model.InterceptorDefinition;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.servers.ServerDialogs;
import cafe.woden.ircclient.ui.servertree.ServerTreeBouncerBackends;
import cafe.woden.ircclient.ui.servertree.ServerTreeUiHooks;
import cafe.woden.ircclient.ui.servertree.actions.ServerTreeInterceptorActions;
import cafe.woden.ircclient.ui.servertree.coordinator.ServerTreeNetworkGroupManager;
import cafe.woden.ircclient.ui.servertree.interaction.ServerTreeRowInteractionHandler;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeClassifier;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeData;
import cafe.woden.ircclient.ui.servertree.policy.ServerTreeBouncerDetachPolicy;
import cafe.woden.ircclient.ui.servertree.policy.ServerTreeServerLabelPolicy;
import cafe.woden.ircclient.ui.servertree.query.ServerTreeNodeAccess;
import cafe.woden.ircclient.ui.servertree.request.ServerTreeRequestEmitter;
import cafe.woden.ircclient.ui.servertree.request.ServerTreeRequestStreams;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeNodeBadgeUpdater;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeRuntimeState;
import cafe.woden.ircclient.ui.servertree.view.ServerTreeContextMenuBuilder;
import cafe.woden.ircclient.ui.servertree.view.ServerTreeQuasselNetworkNodeMenuBuilder;
import cafe.woden.ircclient.ui.servertree.view.ServerTreeServerActionOverlay;
import cafe.woden.ircclient.ui.servertree.view.ServerTreeServerNodeMenuBuilder;
import cafe.woden.ircclient.ui.servertree.view.ServerTreeTargetNodeMenuBuilder;
import cafe.woden.ircclient.ui.servertree.view.ServerTreeTooltipProvider;
import cafe.woden.ircclient.ui.servertree.view.ServerTreeTooltipResolver;
import cafe.woden.ircclient.ui.servertree.view.ServerTreeTooltipTextPolicy;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.swing.Action;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.TreePath;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.jmolecules.architecture.layered.InterfaceLayer;
import org.springframework.stereotype.Component;

/** Factory that assembles tooltip and context-menu collaborators for the server tree UI. */
@InterfaceLayer
@Component
@RequiredArgsConstructor
public final class ServerTreeViewInteractionCollaboratorsFactory {

  private static final UiMessages MESSAGES = UiMessages.bundledDefaults();

  private static final String BOUNCER_CONTROL_LABEL =
      MESSAGES.text("serverTree.node.bouncerControl");

  @NonNull private final ServerTreeContextMenuBuilder contextMenuBuilder;
  @NonNull private final ServerTreeTooltipResolver tooltipResolver;
  @NonNull private final ServerTreeTooltipTextPolicy tooltipTextPolicy;

  public ServerTreeViewInteractionCollaborators create(Inputs inputs) {
    Inputs in = Objects.requireNonNull(inputs, "inputs");
    JTree tree = Objects.requireNonNull(in.tree(), "tree");
    ServerTreeRequestStreams requestStreams =
        Objects.requireNonNull(in.requestStreams(), "requestStreams");

    ServerTreeTooltipProvider tooltipProvider = createTooltipProvider(in, tree);
    Function<MouseEvent, String> tooltipResolver =
        event ->
            this.tooltipResolver.toolTipForEvent(
                Objects.requireNonNull(in.serverActionOverlay(), "serverActionOverlay"),
                tooltipProvider,
                event);
    Function<TreePath, JPopupMenu> contextMenuBuilder =
        createContextMenuBuilder(in, requestStreams);

    return new ServerTreeViewInteractionCollaborators(
        tooltipProvider, tooltipResolver, contextMenuBuilder);
  }

  private ServerTreeTooltipProvider createTooltipProvider(Inputs in, JTree tree) {
    return new ServerTreeTooltipProvider(
        tree,
        ServerTreeTooltipProvider.context(
            Objects.requireNonNull(in.rowInteractionHandler(), "rowInteractionHandler")::serverIdAt,
            Objects.requireNonNull(in.uiHooks(), "uiHooks")::serverPathForId,
            Objects.requireNonNull(in.nodeAccess(), "nodeAccess")::isIrcRootNode,
            in.nodeAccess()::isApplicationRootNode,
            node -> backendIdForNetworksGroupNode(in, node),
            node ->
                Objects.requireNonNull(in.nodeClassifier(), "nodeClassifier")
                    .isInterceptorsGroupNode(
                        Objects.requireNonNull(in.nodeClassifierContext(), "nodeClassifierContext"),
                        node),
            node -> in.nodeClassifier().isMonitorGroupNode(in.nodeClassifierContext(), node),
            node -> in.nodeClassifier().isOtherGroupNode(in.nodeClassifierContext(), node),
            in.uiHooks()::isServerNode,
            in.isQuasselNetworkNode(),
            in.isQuasselEmptyStateNode(),
            in.uiHooks()::connectionStateForServer,
            Objects.requireNonNull(in.runtimeState(), "runtimeState")::desiredOnlineForServer,
            in.runtimeState()::connectionDiagnosticsTipForServer,
            Objects.requireNonNull(in.backendDisplayNameForServer(), "backendDisplayNameForServer"),
            serverId -> backendIdForEphemeralServer(in, serverId),
            (backendId, serverId) -> originForServer(in, backendId, serverId),
            serverId ->
                Objects.requireNonNull(in.serverDisplayNames(), "serverDisplayNames")
                    .getOrDefault(serverId, serverId),
            (backendId, originId, networkKey) ->
                isAutoConnectEnabled(in, backendId, originId, networkKey),
            Objects.requireNonNull(in.isApplicationJfrActive(), "isApplicationJfrActive"),
            nodeData -> isBouncerControlStatusNode(nodeData, in),
            in.quasselNetworkTooltip()),
        tooltipTextPolicy);
  }

  private Function<TreePath, JPopupMenu> createContextMenuBuilder(
      Inputs in, ServerTreeRequestStreams requestStreams) {
    ServerTreeContextMenuBuilder.Contexts contexts =
        new ServerTreeContextMenuBuilder.Contexts(
            ServerTreeContextMenuBuilder.routingContext(
                in.uiHooks()::isServerNode,
                node ->
                    in.nodeClassifier().isInterceptorsGroupNode(in.nodeClassifierContext(), node),
                in.isQuasselNetworkNode(),
                in.isQuasselEmptyStateNode()),
            createServerNodeMenuContext(in),
            createTargetNodeMenuContext(in, requestStreams),
            createQuasselNetworkNodeMenuContext(in));
    return path -> contextMenuBuilder.build(contexts, path);
  }

  private static ServerTreeServerNodeMenuBuilder.Context createServerNodeMenuContext(Inputs in) {
    return ServerTreeServerNodeMenuBuilder.context(
        in.nodeAccess()::isRootServerNode,
        serverId ->
            in.serverLabelPolicy().prettyServerLabel(in.serverLabelPolicyContext(), serverId),
        in.uiHooks()::connectionStateForServer,
        in.runtimeState()::connectionDiagnosticsTipForServer,
        serverId -> serverEntry(in.serverCatalog(), serverId),
        Objects.requireNonNull(in.moveNodeUpAction(), "moveNodeUpAction"),
        Objects.requireNonNull(in.moveNodeDownAction(), "moveNodeDownAction"),
        in.uiHooks()::connectServer,
        in.uiHooks()::disconnectServer,
        Objects.requireNonNull(in.openServerInfoDialog(), "openServerInfoDialog"),
        Objects.requireNonNull(in.requestEmitter(), "requestEmitter")::emitOpenQuasselSetup,
        in.requestEmitter()::emitOpenQuasselNetworkManager,
        serverId -> isQuasselSetupPending(in.runtimeState(), serverId),
        in.supportsQuasselCoreCommands(),
        () -> in.interceptorStore() != null,
        serverId ->
            in.interceptorActions()
                .promptAndAddInterceptor(in.interceptorActionsContext(), serverId),
        () -> in.serverDialogs() != null,
        serverId -> openSaveEphemeralServer(in, serverId),
        serverId -> openEditServer(in, serverId),
        () -> in.runtimeConfig() != null,
        (serverId, defaultValue) ->
            readServerAutoConnectOnStart(in.runtimeConfig(), serverId, defaultValue),
        (serverId, enabled) ->
            rememberServerAutoConnectOnStart(in.runtimeConfig(), serverId, enabled),
        serverId -> backendIdForEphemeralServer(in, serverId),
        (backendId, serverId) -> originForServer(in, backendId, serverId),
        (backendId, originId, networkKey) ->
            isAutoConnectEnabled(in, backendId, originId, networkKey),
        serverId ->
            in.serverLabelPolicy().prettyServerLabel(in.serverLabelPolicyContext(), serverId),
        (backendId, originId, networkKey, enabled) ->
            setAutoConnectEnabled(in, backendId, originId, networkKey, enabled),
        backendId -> refreshAutoConnectBadges(in, backendId),
        node -> in.nodeClassifier().owningServerIdForNode(in.nodeClassifierContext(), node));
  }

  private static ServerTreeTargetNodeMenuBuilder.Context createTargetNodeMenuContext(
      Inputs in, ServerTreeRequestStreams requestStreams) {
    return ServerTreeTargetNodeMenuBuilder.context(
        in.uiHooks()::openPinnedChat,
        Objects.requireNonNull(in.moveNodeUpAction(), "moveNodeUpAction"),
        Objects.requireNonNull(in.moveNodeDownAction(), "moveNodeDownAction"),
        in.uiHooks()::confirmAndClearLog,
        in.isChannelDisconnected(),
        in.uiHooks()::joinChannel,
        in.uiHooks()::disconnectChannel,
        in.uiHooks()::closeChannel,
        serverId ->
            in.bouncerDetachPolicy()
                .supportsBouncerDetach(in.bouncerDetachPolicyContext(), serverId),
        in.uiHooks()::bouncerDetachChannel,
        in.isChannelAutoReattach(),
        in.setChannelAutoReattach(),
        in.isChannelPinned(),
        in.setChannelPinned(),
        in.isChannelMuted(),
        in.setChannelMuted(),
        requestStreams::emitChannelModeDetailsRequest,
        requestStreams::emitChannelModeRefreshRequest,
        in.canEditChannelModes(),
        (target, channelLabel) ->
            promptAndRequestChannelModeSet(in, requestStreams, target, channelLabel),
        in.uiHooks()::closeTarget,
        target -> interceptorDefinition(in.interceptorStore(), target),
        () -> in.interceptorStore() != null,
        (target, enabled) ->
            in.interceptorActions()
                .setInterceptorEnabled(in.interceptorActionsContext(), target, enabled),
        (target, label) ->
            in.interceptorActions()
                .promptRenameInterceptor(in.interceptorActionsContext(), target, label),
        (target, label) ->
            in.interceptorActions()
                .confirmDeleteInterceptor(in.interceptorActionsContext(), target, label));
  }

  private static ServerTreeQuasselNetworkNodeMenuBuilder.Context
      createQuasselNetworkNodeMenuContext(Inputs in) {
    return ServerTreeQuasselNetworkNodeMenuBuilder.context(
        in.uiHooks()::openPinnedChat,
        (serverId, networkToken) ->
            in.requestEmitter()
                .emitOpenQuasselNetworkManager(
                    encodeQuasselNetworkManagerAction(serverId, "connect", networkToken)),
        (serverId, networkToken) ->
            in.requestEmitter()
                .emitOpenQuasselNetworkManager(
                    encodeQuasselNetworkManagerAction(serverId, "disconnect", networkToken)),
        (serverId, networkToken) ->
            in.requestEmitter()
                .emitOpenQuasselNetworkManager(
                    encodeQuasselNetworkManagerAction(serverId, "remove", networkToken)),
        serverId ->
            in.requestEmitter()
                .emitOpenQuasselNetworkManager(
                    encodeQuasselNetworkManagerAction(serverId, "add", "")),
        (serverId, networkToken, networkLabel) ->
            confirmRemoveQuasselNetwork(in, networkToken, networkLabel),
        Objects.requireNonNull(in.requestEmitter(), "requestEmitter")::emitOpenQuasselSetup,
        in.requestEmitter()::emitOpenQuasselNetworkManager,
        serverId -> isQuasselSetupPending(in.runtimeState(), serverId));
  }

  private static String encodeQuasselNetworkManagerAction(
      String serverId, String verb, String networkToken) {
    String sid = Objects.toString(serverId, "").trim();
    String op = Objects.toString(verb, "").trim().toLowerCase(java.util.Locale.ROOT);
    String token = Objects.toString(networkToken, "").trim();
    if (sid.isEmpty()) return "";
    if (op.isEmpty()) return sid;
    if (token.isEmpty()) return sid + " " + op;
    return sid + " " + op + " " + token;
  }

  private static boolean confirmRemoveQuasselNetwork(
      Inputs in, String networkToken, String networkLabel) {
    String token = Objects.toString(networkToken, "").trim();
    String label = Objects.toString(networkLabel, "").trim();
    String display = label.isEmpty() ? token : label;
    if (display.isEmpty())
      display = MESSAGES.text("serverTree.quasselNetwork.fallback.thisNetwork");
    java.awt.Component owner = in.ownerComponent();
    int choice =
        JOptionPane.showConfirmDialog(
            owner,
            MESSAGES.text("serverTree.quasselNetwork.confirmRemove.message", display),
            MESSAGES.text("serverTree.quasselNetwork.confirmRemove.title"),
            JOptionPane.YES_NO_OPTION,
            JOptionPane.WARNING_MESSAGE);
    return choice == JOptionPane.YES_OPTION;
  }

  private static Optional<ServerEntry> serverEntry(
      ServerCatalogPort serverCatalog, String serverId) {
    return serverCatalog == null ? Optional.empty() : serverCatalog.findEntry(serverId);
  }

  private static void openSaveEphemeralServer(Inputs in, String serverId) {
    ServerDialogs dialogs = in.serverDialogs();
    if (dialogs == null) return;
    Window window = SwingUtilities.getWindowAncestor(in.ownerComponent());
    dialogs.openSaveEphemeralServer(window, serverId);
  }

  private static void openEditServer(Inputs in, String serverId) {
    ServerDialogs dialogs = in.serverDialogs();
    if (dialogs == null) return;
    Window window = SwingUtilities.getWindowAncestor(in.ownerComponent());
    dialogs.openEditServer(window, serverId);
  }

  private static boolean readServerAutoConnectOnStart(
      ServerAutoConnectRuntimeConfigPort runtimeConfig, String serverId, boolean defaultValue) {
    return runtimeConfig == null
        ? defaultValue
        : runtimeConfig.readServerAutoConnectOnStart(serverId, defaultValue);
  }

  private static void rememberServerAutoConnectOnStart(
      ServerAutoConnectRuntimeConfigPort runtimeConfig, String serverId, boolean enabled) {
    if (runtimeConfig == null) return;
    runtimeConfig.rememberServerAutoConnectOnStart(serverId, enabled);
  }

  private static String originFromServerId(String backendId, String serverId) {
    String prefix = ServerTreeBouncerBackends.prefixFor(backendId);
    if (prefix == null || prefix.isBlank()) return null;
    return ServerTreeNetworkGroupManager.parseOriginFromCompoundServerId(serverId, prefix);
  }

  private static String originForServer(Inputs inputs, String backendId, String serverId) {
    if (inputs == null) {
      return originFromServerId(backendId, serverId);
    }
    if (inputs.serverLabelPolicy() != null) {
      String resolved =
          inputs
              .serverLabelPolicy()
              .originForServer(inputs.serverLabelPolicyContext(), backendId, serverId);
      if (resolved != null && !resolved.isBlank()) {
        return resolved;
      }
    }
    Map<String, String> originsByServerId = originMapForBackend(inputs, backendId);
    String mapped = originsByServerId.get(serverId);
    return mapped == null || mapped.isBlank() ? originFromServerId(backendId, serverId) : mapped;
  }

  private static String backendIdForNetworksGroupNode(
      Inputs inputs, javax.swing.tree.DefaultMutableTreeNode node) {
    if (inputs == null
        || inputs.networkGroupManager() == null
        || inputs.networkGroupManagerContext() == null
        || node == null) {
      return null;
    }
    return inputs
        .networkGroupManager()
        .backendIdForNetworksGroupNode(inputs.networkGroupManagerContext(), node);
  }

  private static String backendIdForEphemeralServer(Inputs inputs, String serverId) {
    if (inputs == null || inputs.serverLabelPolicy() == null) {
      return null;
    }
    return inputs
        .serverLabelPolicy()
        .backendIdForEphemeralServer(inputs.serverLabelPolicyContext(), serverId);
  }

  private static boolean isAutoConnectEnabled(
      Inputs inputs, String backendId, String originId, String networkKey) {
    if (inputs != null && inputs.serverLabelPolicy() != null) {
      return inputs
          .serverLabelPolicy()
          .isAutoConnectEnabled(inputs.serverLabelPolicyContext(), backendId, originId, networkKey);
    }
    String backend = normalizeBackendId(backendId);
    String origin = Objects.toString(originId, "").trim();
    String network = Objects.toString(networkKey, "").trim();
    if (backend.isEmpty() || origin.isEmpty() || network.isEmpty()) return false;
    BouncerAutoConnectStore store = autoConnectStoreForBackend(inputs, backend);
    return store != null && store.isEnabled(origin, network);
  }

  private static void setAutoConnectEnabled(
      Inputs inputs, String backendId, String originId, String networkKey, boolean enabled) {
    String backend = normalizeBackendId(backendId);
    if (backend.isEmpty()) return;
    BouncerAutoConnectStore store = autoConnectStoreForBackend(inputs, backend);
    if (store == null) return;
    String origin = Objects.toString(originId, "").trim();
    String network = Objects.toString(networkKey, "").trim();
    if (origin.isEmpty() || network.isEmpty()) return;
    store.setEnabled(origin, network, enabled);
  }

  private static void refreshAutoConnectBadges(Inputs inputs, String backendId) {
    if (inputs == null || inputs.nodeBadgeUpdater() == null) return;
    inputs.nodeBadgeUpdater().refreshAutoConnectBadges(inputs.nodeBadgeUpdaterContext(), backendId);
  }

  private static Set<String> orderedBackendIds(Inputs inputs) {
    LinkedHashSet<String> backendIds = new LinkedHashSet<>(ServerTreeBouncerBackends.orderedIds());
    if (inputs != null && inputs.bouncerControlServerIdsByBackendId() != null) {
      backendIds.addAll(inputs.bouncerControlServerIdsByBackendId().keySet());
    }
    if (inputs != null && inputs.originByServerIdByBackendId() != null) {
      backendIds.addAll(inputs.originByServerIdByBackendId().keySet());
    }
    return backendIds;
  }

  private static String normalizeBackendId(String backendId) {
    return Objects.toString(backendId, "").trim().toLowerCase(java.util.Locale.ROOT);
  }

  private static BouncerAutoConnectStore autoConnectStoreForBackend(
      Inputs inputs, String backendId) {
    if (inputs == null || inputs.autoConnectStoreByBackendId() == null) {
      return null;
    }
    String backend = normalizeBackendId(backendId);
    if (backend.isEmpty()) return null;
    return inputs.autoConnectStoreByBackendId().get(backend);
  }

  private static void promptAndRequestChannelModeSet(
      Inputs in, ServerTreeRequestStreams requestStreams, TargetRef target, String channelLabel) {
    if (target == null || !target.isChannel()) return;
    if (!in.canEditChannelModes().test(target)) return;
    if (GraphicsEnvironment.isHeadless()) return;

    Window owner = SwingUtilities.getWindowAncestor(in.ownerComponent());
    String pretty =
        Objects.toString(channelLabel, "").isBlank()
            ? target.target()
            : Objects.toString(channelLabel, "");
    String modeSpec =
        Objects.toString(
                JOptionPane.showInputDialog(
                    owner,
                    MESSAGES.text("serverTree.channelModes.prompt.message", pretty),
                    MESSAGES.text("serverTree.channelModes.prompt.title"),
                    JOptionPane.QUESTION_MESSAGE),
                "")
            .trim();
    if (modeSpec.isEmpty()) return;
    requestStreams.emitChannelModeSetRequest(target, modeSpec);
  }

  private static boolean isQuasselSetupPending(
      ServerTreeRuntimeState runtimeState, String serverId) {
    if (runtimeState == null) return false;
    String diagnostics =
        Objects.toString(runtimeState.connectionDiagnosticsTipForServer(serverId), "")
            .toLowerCase(java.util.Locale.ROOT);
    return diagnostics.contains("setup required")
        || diagnostics.contains("setup is required")
        || diagnostics.contains("not configured for client logins");
  }

  private static boolean isBouncerControlStatusNode(ServerTreeNodeData nodeData, Inputs inputs) {
    if (nodeData == null || nodeData.ref == null || !nodeData.ref.isStatus()) {
      return false;
    }
    if (!BOUNCER_CONTROL_LABEL.equals(nodeData.label)) {
      return false;
    }
    String serverId = nodeData.ref.serverId();
    return isBouncerControlServer(inputs, serverId);
  }

  private static boolean isBouncerControlServer(Inputs inputs, String serverId) {
    if (inputs == null || inputs.bouncerControlServerIdsByBackendId() == null) {
      return false;
    }
    for (Set<String> serverIds : inputs.bouncerControlServerIdsByBackendId().values()) {
      if (serverIds != null && serverIds.contains(serverId)) {
        return true;
      }
    }
    return false;
  }

  private static Map<String, String> originMapForBackend(Inputs inputs, String backendId) {
    if (inputs == null || inputs.originByServerIdByBackendId() == null) {
      return Map.of();
    }
    Map<String, String> origins =
        inputs.originByServerIdByBackendId().getOrDefault(backendId, Map.of());
    return origins == null ? Map.of() : origins;
  }

  private static InterceptorDefinition interceptorDefinition(
      InterceptorStorePort interceptorStore, TargetRef target) {
    if (interceptorStore == null || target == null || !target.isInterceptor()) return null;
    String serverId = InterceptorScope.scopedServerIdForTarget(target);
    String interceptorId = Objects.toString(target.interceptorId(), "").trim();
    if (serverId.isEmpty() || interceptorId.isEmpty()) return null;
    return interceptorStore.interceptor(serverId, interceptorId);
  }

  public record Inputs(
      JTree tree,
      ServerTreeRowInteractionHandler rowInteractionHandler,
      ServerTreeUiHooks uiHooks,
      ServerTreeNodeAccess nodeAccess,
      ServerTreeNetworkGroupManager networkGroupManager,
      ServerTreeNetworkGroupManager.Context networkGroupManagerContext,
      ServerTreeNodeClassifier nodeClassifier,
      ServerTreeNodeClassifier.Context nodeClassifierContext,
      ServerTreeRuntimeState runtimeState,
      ServerTreeServerLabelPolicy serverLabelPolicy,
      ServerTreeServerLabelPolicy.Context serverLabelPolicyContext,
      Map<String, String> serverDisplayNames,
      java.util.function.Function<String, String> backendDisplayNameForServer,
      Map<String, Set<String>> bouncerControlServerIdsByBackendId,
      Map<String, Map<String, String>> originByServerIdByBackendId,
      Map<String, BouncerAutoConnectStore> autoConnectStoreByBackendId,
      Supplier<Boolean> isApplicationJfrActive,
      ServerTreeServerActionOverlay serverActionOverlay,
      ServerCatalogPort serverCatalog,
      Supplier<Action> moveNodeUpAction,
      Supplier<Action> moveNodeDownAction,
      java.util.function.Consumer<String> openServerInfoDialog,
      ServerTreeRequestEmitter requestEmitter,
      InterceptorStorePort interceptorStore,
      ServerTreeInterceptorActions interceptorActions,
      ServerTreeInterceptorActions.Context interceptorActionsContext,
      ServerDialogs serverDialogs,
      java.awt.Component ownerComponent,
      ServerAutoConnectRuntimeConfigPort runtimeConfig,
      ServerTreeNodeBadgeUpdater nodeBadgeUpdater,
      ServerTreeNodeBadgeUpdater.Context nodeBadgeUpdaterContext,
      ServerTreeBouncerDetachPolicy bouncerDetachPolicy,
      ServerTreeBouncerDetachPolicy.Context bouncerDetachPolicyContext,
      Predicate<TargetRef> isChannelDisconnected,
      Predicate<TargetRef> isChannelAutoReattach,
      BiConsumer<TargetRef, Boolean> setChannelAutoReattach,
      Predicate<TargetRef> isChannelPinned,
      BiConsumer<TargetRef, Boolean> setChannelPinned,
      Predicate<TargetRef> isChannelMuted,
      BiConsumer<TargetRef, Boolean> setChannelMuted,
      ServerTreeRequestStreams requestStreams,
      Predicate<TargetRef> canEditChannelModes,
      Predicate<String> supportsQuasselCoreCommands,
      Predicate<javax.swing.tree.DefaultMutableTreeNode> isQuasselNetworkNode,
      Predicate<javax.swing.tree.DefaultMutableTreeNode> isQuasselEmptyStateNode,
      BiFunction<String, String, String> quasselNetworkTooltip) {}
}

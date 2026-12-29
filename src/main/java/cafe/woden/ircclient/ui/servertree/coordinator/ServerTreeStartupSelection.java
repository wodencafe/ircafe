package cafe.woden.ircclient.ui.servertree.coordinator;

import cafe.woden.ircclient.config.api.SelectedTargetRuntimeConfigPort;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.servertree.ServerTreeConventions;
import cafe.woden.ircclient.ui.servertree.policy.ServerTreeSelectionFallbackPolicy;
import cafe.woden.ircclient.ui.servertree.policy.ServerTreeStartupSelectionRestorer;
import cafe.woden.ircclient.ui.servertree.query.ServerTreeServerNodeResolver;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Chooses what one tree selects by itself: the target remembered from the last session once it is
 * shown, and a default until then.
 */
public final class ServerTreeStartupSelection {

  private final ServerTreeSelectionFallbackPolicy fallbackPolicy;
  private final ServerTreeSelectionFallbackPolicy.Context fallbackContext;
  private final ServerTreeStartupSelectionRestorer restorer;
  private final ServerTreeStartupSelectionRestorer.Context restorerContext;
  private final ServerTreeServerNodeResolver serverNodes;
  private final ServerTreeServerNodeResolver.Context serverNodesContext;

  private TargetRef remembered;
  private boolean completed;

  /**
   * @param runtimeConfig may be null; then nothing is remembered
   */
  public ServerTreeStartupSelection(
      ServerTreeSelectionFallbackPolicy fallbackPolicy,
      ServerTreeSelectionFallbackPolicy.Context fallbackContext,
      ServerTreeStartupSelectionRestorer restorer,
      ServerTreeServerNodeResolver serverNodes,
      ServerTreeServerNodeResolver.Context serverNodesContext,
      SelectedTargetRuntimeConfigPort runtimeConfig,
      Predicate<TargetRef> hasLeaf,
      Consumer<TargetRef> selectTarget) {
    this.fallbackPolicy = Objects.requireNonNull(fallbackPolicy, "fallbackPolicy");
    this.fallbackContext = Objects.requireNonNull(fallbackContext, "fallbackContext");
    this.restorer = Objects.requireNonNull(restorer, "restorer");
    this.serverNodes = Objects.requireNonNull(serverNodes, "serverNodes");
    this.serverNodesContext = Objects.requireNonNull(serverNodesContext, "serverNodesContext");
    this.remembered = ServerTreeStartupSelectionRestorer.readRememberedSelection(runtimeConfig);
    this.restorerContext =
        ServerTreeStartupSelectionRestorer.context(
            () -> remembered,
            ref -> remembered = ref,
            ServerTreeConventions::normalizeServerId,
            hasLeaf,
            serverId -> serverNodes.isMonitorGroupShown(serverNodesContext, serverId),
            serverId -> serverNodes.isInterceptorsGroupShown(serverNodesContext, serverId),
            selectTarget);
  }

  /** Whether a selection was made since the tree was created. */
  public boolean isCompleted() {
    return completed;
  }

  public void markCompleted() {
    completed = true;
  }

  /** Returns the server to start on, preferring the remembered one; empty if there is none. */
  public String firstServerId() {
    return serverNodes.firstServerIdOrEmpty(
        serverNodesContext, () -> restorer.rememberedSelection(restorerContext));
  }

  /** Selects the remembered target if it is shown on this server, else the server's default. */
  public void selectForServer(String serverId) {
    if (restorer.tryRestoreForServer(restorerContext, serverId)) return;
    fallbackPolicy.selectStartupDefaultForServer(fallbackContext, serverId);
  }

  /** Selects the remembered target if it was just added to the tree. */
  public void targetAdded(TargetRef ref) {
    restorer.tryRestoreAfterEnsure(restorerContext, ref);
  }

  /** Selects something else on a server whose selected node was hidden. */
  public void selectFallbackForServer(String serverId) {
    fallbackPolicy.selectBestFallbackForServer(fallbackContext, serverId);
  }
}

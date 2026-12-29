package cafe.woden.ircclient.ui.servertree.coordinator;

import cafe.woden.ircclient.ui.servertree.ServerTreeConventions;
import cafe.woden.ircclient.ui.servertree.model.ServerNodes;
import cafe.woden.ircclient.ui.servertree.resolver.ServerTreeQuasselNetworkParentResolver;
import cafe.woden.ircclient.ui.servertree.resolver.ServerTreeQuasselNetworkParentResolver.NetworkPresentation;
import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.swing.SwingUtilities;

/** Keeps the network nodes below Quassel servers up to date, and provides their tooltips. */
public final class ServerTreeQuasselNetworks {

  private static final BiFunction<String, String, String> NO_TOOLTIPS = (serverId, token) -> "";

  private final ServerTreeQuasselNetworkParentResolver networkNodes;
  private final Function<String, ServerNodes> serverNodesForServer;
  private final Predicate<String> isServerConnected;
  private final Runnable repaintTree;
  private volatile BiFunction<String, String, String> tooltipProvider = NO_TOOLTIPS;

  public ServerTreeQuasselNetworks(
      ServerTreeQuasselNetworkParentResolver networkNodes,
      Function<String, ServerNodes> serverNodesForServer,
      Predicate<String> isServerConnected,
      Runnable repaintTree) {
    this.networkNodes = Objects.requireNonNull(networkNodes, "networkNodes");
    this.serverNodesForServer =
        Objects.requireNonNull(serverNodesForServer, "serverNodesForServer");
    this.isServerConnected = Objects.requireNonNull(isServerConnected, "isServerConnected");
    this.repaintTree = Objects.requireNonNull(repaintTree, "repaintTree");
  }

  /** Prepares a server that was just added to the tree. */
  public void serverAdded(String serverId, ServerNodes serverNodes) {
    networkNodes.initializeServer(serverId, serverNodes, isServerConnected.test(serverId));
  }

  public void serverRemoved(String serverId) {
    networkNodes.forgetServer(serverId);
  }

  /**
   * Makes the tree show exactly these networks for a server.
   *
   * <p>Safe to call from any thread.
   *
   * @param networks may be null, which means none
   */
  public void sync(String serverId, List<NetworkPresentation> networks) {
    String sid = ServerTreeConventions.normalizeServerId(serverId);
    if (sid.isEmpty()) return;
    List<NetworkPresentation> safeNetworks = networks == null ? List.of() : List.copyOf(networks);

    if (SwingUtilities.isEventDispatchThread()) {
      syncOnEdt(sid, safeNetworks);
    } else {
      SwingUtilities.invokeLater(() -> syncOnEdt(sid, safeNetworks));
    }
  }

  private void syncOnEdt(String serverId, List<NetworkPresentation> networks) {
    ServerNodes serverNodes = serverNodesForServer.apply(serverId);
    if (serverNodes == null) return;
    networkNodes.syncServerNetworks(
        serverId, serverNodes, networks, isServerConnected.test(serverId));
    repaintTree.run();
  }

  /**
   * @param provider gets the server id and the network token; null means no tooltips
   */
  public void setTooltipProvider(BiFunction<String, String, String> provider) {
    tooltipProvider = provider == null ? NO_TOOLTIPS : provider;
  }

  /** Returns the network's tooltip, or an empty string if there is none. */
  public String tooltip(String serverId, String networkToken) {
    String sid = Objects.toString(serverId, "").trim();
    String token = Objects.toString(networkToken, "").trim();
    if (sid.isEmpty() || token.isEmpty()) return "";
    return Objects.toString(tooltipProvider.apply(sid, token), "").trim();
  }
}

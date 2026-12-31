package cafe.woden.ircclient.ui.servertree.query;

import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.servertree.model.ServerNodes;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.swing.tree.DefaultMutableTreeNode;
import org.jmolecules.architecture.layered.InterfaceLayer;
import org.springframework.stereotype.Component;

/** Resolves server-scoped tree nodes and first-server selection candidates. */
@InterfaceLayer
@Component
public final class ServerTreeServerNodeResolver {
  public interface Context {
    Map<String, ServerNodes> servers();

    Map<TargetRef, DefaultMutableTreeNode> leaves();

    Function<String, String> normalizeServerId();

    /** Whether a node is in the tree; the networks of a removed bouncer are not. */
    Predicate<DefaultMutableTreeNode> isShown();
  }

  private record DefaultContext(
      Map<String, ServerNodes> servers,
      Map<TargetRef, DefaultMutableTreeNode> leaves,
      Function<String, String> normalizeServerId,
      Predicate<DefaultMutableTreeNode> isShown)
      implements Context {}

  public static Context context(
      Map<String, ServerNodes> servers,
      Map<TargetRef, DefaultMutableTreeNode> leaves,
      Function<String, String> normalizeServerId,
      Predicate<DefaultMutableTreeNode> isShown) {
    return new DefaultContext(
        Objects.requireNonNull(servers, "servers"),
        Objects.requireNonNull(leaves, "leaves"),
        Objects.requireNonNull(normalizeServerId, "normalizeServerId"),
        Objects.requireNonNull(isShown, "isShown"));
  }

  public ServerNodes serverNodesForServer(Context context, String serverId) {
    Context in = Objects.requireNonNull(context, "context");
    String sid = normalize(in, serverId);
    if (sid.isEmpty()) return null;
    return in.servers().get(sid);
  }

  public boolean hasServer(Context context, String serverId) {
    return serverNodesForServer(context, serverId) != null;
  }

  public DefaultMutableTreeNode serverNodeForServer(Context context, String serverId) {
    ServerNodes nodes = serverNodesForServer(context, serverId);
    return nodes == null ? null : nodes.serverNode;
  }

  public DefaultMutableTreeNode privateMessagesNodeForServer(Context context, String serverId) {
    ServerNodes nodes = serverNodesForServer(context, serverId);
    return nodes == null ? null : nodes.pmNode;
  }

  public DefaultMutableTreeNode channelListNodeForServer(Context context, String serverId) {
    Context in = Objects.requireNonNull(context, "context");
    ServerNodes nodes = serverNodesForServer(in, serverId);
    if (nodes == null || nodes.channelListRef == null) return null;
    return in.leaves().get(nodes.channelListRef);
  }

  public DefaultMutableTreeNode monitorNodeForServer(Context context, String serverId) {
    ServerNodes nodes = serverNodesForServer(context, serverId);
    return nodes == null ? null : nodes.monitorNode;
  }

  public DefaultMutableTreeNode interceptorsNodeForServer(Context context, String serverId) {
    ServerNodes nodes = serverNodesForServer(context, serverId);
    return nodes == null ? null : nodes.interceptorsNode;
  }

  /** Whether the server's Monitor group is shown, so that it can be selected. */
  public boolean isMonitorGroupShown(Context context, String serverId) {
    ServerNodes nodes = serverNodesForServer(context, serverId);
    return nodes != null && isGroupShown(nodes, nodes.monitorNode);
  }

  /** Whether the server's Interceptors group is shown, so that it can be selected. */
  public boolean isInterceptorsGroupShown(Context context, String serverId) {
    ServerNodes nodes = serverNodesForServer(context, serverId);
    return nodes != null && isGroupShown(nodes, nodes.interceptorsNode);
  }

  private static boolean isGroupShown(ServerNodes nodes, DefaultMutableTreeNode group) {
    if (group == null) return false;
    return group.getParent() == nodes.serverNode || group.getParent() == nodes.otherNode;
  }

  public String firstServerIdOrEmpty(
      Context context, Supplier<TargetRef> rememberedSelectionSupplier) {
    Context in = Objects.requireNonNull(context, "context");
    TargetRef remembered =
        rememberedSelectionSupplier == null ? null : rememberedSelectionSupplier.get();
    if (remembered != null) {
      ServerNodes preferred = serverNodesForServer(in, remembered.serverId());
      if (preferred != null && in.isShown().test(preferred.serverNode)) {
        return normalize(in, remembered.serverId());
      }
    }
    TargetRef firstStatusRef = firstServerStatusRefOrNull(in);
    return firstStatusRef == null ? "" : firstStatusRef.serverId();
  }

  public TargetRef firstServerStatusRefOrNull(Context context) {
    Context in = Objects.requireNonNull(context, "context");
    return in.servers().values().stream()
        .filter(sn -> in.isShown().test(sn.serverNode))
        .findFirst()
        .map(sn -> sn.statusRef)
        .orElse(null);
  }

  private String normalize(Context context, String serverId) {
    return Objects.toString(context.normalizeServerId().apply(serverId), "").trim();
  }
}

package cafe.woden.ircclient.ui.servertree.query;

import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.servertree.ServerTreeConventions;
import cafe.woden.ircclient.ui.servertree.model.ServerNodes;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import javax.swing.tree.DefaultMutableTreeNode;

/** Finds the servers of one tree and their nodes. Lookups return null if there is no such node. */
public final class ServerTreeServerLookup {

  private final ServerTreeServerNodeResolver resolver;
  private final ServerTreeServerNodeResolver.Context context;

  public ServerTreeServerLookup(
      ServerTreeServerNodeResolver resolver,
      Map<String, ServerNodes> servers,
      Map<TargetRef, DefaultMutableTreeNode> leaves,
      DefaultMutableTreeNode root) {
    Objects.requireNonNull(root, "root");
    this.resolver = Objects.requireNonNull(resolver, "resolver");
    this.context =
        ServerTreeServerNodeResolver.context(
            servers,
            leaves,
            ServerTreeConventions::normalizeServerId,
            node -> node.getRoot() == root);
  }

  public boolean hasServer(String serverId) {
    return resolver.hasServer(context, serverId);
  }

  public ServerNodes nodes(String serverId) {
    return resolver.serverNodesForServer(context, serverId);
  }

  public DefaultMutableTreeNode serverNode(String serverId) {
    return resolver.serverNodeForServer(context, serverId);
  }

  public DefaultMutableTreeNode privateMessagesNode(String serverId) {
    return resolver.privateMessagesNodeForServer(context, serverId);
  }

  public DefaultMutableTreeNode channelListNode(String serverId) {
    return resolver.channelListNodeForServer(context, serverId);
  }

  public DefaultMutableTreeNode monitorNode(String serverId) {
    return resolver.monitorNodeForServer(context, serverId);
  }

  public DefaultMutableTreeNode interceptorsNode(String serverId) {
    return resolver.interceptorsNodeForServer(context, serverId);
  }

  /** Whether the server's Monitor group is shown, so that it can be selected. */
  public boolean isMonitorGroupShown(String serverId) {
    return resolver.isMonitorGroupShown(context, serverId);
  }

  /** Whether the server's Interceptors group is shown, so that it can be selected. */
  public boolean isInterceptorsGroupShown(String serverId) {
    return resolver.isInterceptorsGroupShown(context, serverId);
  }

  /** Returns the remembered selection's server if shown, else the first shown; may be empty. */
  public String firstServerId(Supplier<TargetRef> rememberedSelection) {
    return resolver.firstServerIdOrEmpty(context, rememberedSelection);
  }

  public TargetRef firstServerStatusRef() {
    return resolver.firstServerStatusRefOrNull(context);
  }
}

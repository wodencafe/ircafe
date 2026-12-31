package cafe.woden.ircclient.ui.servertree.resolver;

import cafe.woden.ircclient.ui.servertree.state.ServerTreeBouncerServers;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.swing.tree.DefaultMutableTreeNode;

/** Knows which node of one tree each server belongs below. */
public final class ServerTreeServerParents {

  private final ServerTreeServerParentResolver resolver;
  private final ServerTreeServerParentResolver.Context context;

  /**
   * Creates the parents of a tree's servers.
   *
   * @param addServer adds the bouncer of a network if it is not in the tree yet
   * @param networkGroup returns the node for the networks of a bouncer, given the kind of bouncer
   *     and its server, or null if there is none
   */
  public ServerTreeServerParents(
      ServerTreeServerParentResolver resolver,
      ServerTreeBouncerServers bouncerServers,
      Predicate<String> hasServer,
      Consumer<String> addServer,
      DefaultMutableTreeNode ircRoot,
      BiFunction<String, String, DefaultMutableTreeNode> networkGroup) {
    this.resolver = Objects.requireNonNull(resolver, "resolver");
    Objects.requireNonNull(ircRoot, "ircRoot");
    this.context =
        ServerTreeServerParentResolver.context(
            bouncerServers, hasServer, addServer, () -> ircRoot, networkGroup);
  }

  /** Returns the network group of a server's bouncer, or the "IRC" node for any other server. */
  public DefaultMutableTreeNode parentFor(String serverId) {
    return resolver.resolveParentForServer(context, serverId);
  }
}

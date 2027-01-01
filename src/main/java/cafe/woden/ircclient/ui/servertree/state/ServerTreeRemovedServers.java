package cafe.woden.ircclient.ui.servertree.state;

import cafe.woden.ircclient.interceptors.api.InterceptorStorePort;
import cafe.woden.ircclient.model.TargetRef;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import javax.swing.tree.DefaultMutableTreeNode;

/** Forgets what one tree knows about the servers that are removed from it. */
public final class ServerTreeRemovedServers {

  private final ServerTreeServerStateCleaner cleaner;
  private final ServerTreeServerStateCleaner.Context context;

  /** Creates the cleanup of a tree; without an interceptor store, there are no hits to clear. */
  public ServerTreeRemovedServers(
      ServerTreeServerStateCleaner cleaner,
      InterceptorStorePort interceptorStore,
      ServerTreeRuntimeState runtimeState,
      ServerTreeChannelStateStore channelStateStore,
      Map<TargetRef, DefaultMutableTreeNode> leaves,
      Set<DefaultMutableTreeNode> typingActivityNodes,
      Consumer<String> clearHoveredServer,
      Consumer<String> clearPrivateMessageOnlineStates) {
    this.cleaner = Objects.requireNonNull(cleaner, "cleaner");
    Objects.requireNonNull(runtimeState, "runtimeState");
    Objects.requireNonNull(channelStateStore, "channelStateStore");
    this.context =
        ServerTreeServerStateCleaner.context(
            interceptorStore,
            clearHoveredServer,
            runtimeState::removeServer,
            channelStateStore::clearServer,
            clearPrivateMessageOnlineStates,
            leaves,
            typingActivityNodes);
  }

  /** Forgets a server's connection, channels, private messages and interceptor hits. */
  public void forget(String serverId) {
    cleaner.cleanupServerState(context, serverId);
  }
}

package cafe.woden.ircclient.ui.servertree.coordinator;

import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.servertree.state.ServerTreePrivateMessageOnlineStateStore;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.swing.tree.DefaultMutableTreeNode;

/** Records who is online for one tree and refreshes their private-message nodes. */
public final class ServerTreePrivateMessagePresence {

  private final ServerTreePrivateMessageOnlineStateCoordinator coordinator;
  private final ServerTreePrivateMessageOnlineStateCoordinator.Context context;

  public ServerTreePrivateMessagePresence(
      ServerTreePrivateMessageOnlineStateCoordinator coordinator,
      ServerTreePrivateMessageOnlineStateStore store,
      Map<TargetRef, DefaultMutableTreeNode> leaves,
      Consumer<DefaultMutableTreeNode> nodeChanged,
      Predicate<TargetRef> isPrivateMessageTarget) {
    this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
    this.context =
        ServerTreePrivateMessageOnlineStateCoordinator.context(
            store, leaves, nodeChanged, isPrivateMessageTarget);
  }

  public void setOnline(String serverId, String nick, boolean online) {
    coordinator.setPrivateMessageOnlineState(context, serverId, nick, online);
  }

  /** Shows everyone on this server as offline until they are reported online again. */
  public void clearServer(String serverId) {
    coordinator.clearPrivateMessageOnlineStates(context, serverId);
  }
}

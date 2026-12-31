package cafe.woden.ircclient.ui.servertree.policy;

import cafe.woden.ircclient.ui.servertree.state.ServerTreeBouncerServers;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeRuntimeState;
import java.util.Objects;

/** Decides which servers of one tree can have their channels detached by a bouncer. */
public final class ServerTreeBouncerDetach {

  private final ServerTreeBouncerDetachPolicy policy;
  private final ServerTreeBouncerDetachPolicy.Context context;

  public ServerTreeBouncerDetach(
      ServerTreeBouncerDetachPolicy policy,
      ServerTreeBouncerServers bouncerServers,
      ServerTreeRuntimeState runtimeState,
      ServerTreeServerLabels serverLabels) {
    this.policy = Objects.requireNonNull(policy, "policy");
    Objects.requireNonNull(runtimeState, "runtimeState");
    Objects.requireNonNull(serverLabels, "serverLabels");
    this.context =
        ServerTreeBouncerDetachPolicy.context(
            bouncerServers,
            runtimeState::connectionStateForServer,
            serverLabels::backendIdOf,
            runtimeState::offersCapability);
  }

  /** Whether a server is connected and is, or is reached through, a bouncer. */
  public boolean isSupported(String serverId) {
    return policy.supportsBouncerDetach(context, serverId);
  }
}

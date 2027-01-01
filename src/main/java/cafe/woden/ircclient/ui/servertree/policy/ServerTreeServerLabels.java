package cafe.woden.ircclient.ui.servertree.policy;

import cafe.woden.ircclient.ui.servertree.state.ServerTreeBouncerAutoConnect;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeBouncerServers;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** The names shown for the servers of one tree, and the bouncers that some of them come from. */
public final class ServerTreeServerLabels {

  private final ServerTreeServerLabelPolicy policy;
  private final ServerTreeServerLabelPolicy.Context context;

  public ServerTreeServerLabels(
      ServerTreeServerLabelPolicy policy,
      Map<String, String> serverDisplayNames,
      Set<String> ephemeralServerIds,
      ServerTreeBouncerServers bouncerServers,
      ServerTreeBouncerAutoConnect bouncerAutoConnect) {
    this.policy = Objects.requireNonNull(policy, "policy");
    this.context =
        ServerTreeServerLabelPolicy.context(
            serverDisplayNames, ephemeralServerIds, bouncerServers, bouncerAutoConnect);
  }

  /** Returns the server's name, marked if it is a bouncer network that connects by itself. */
  public String label(String serverId) {
    return policy.prettyServerLabel(context, serverId);
  }

  /** Returns the kind of bouncer that reported this server, or null if none did. */
  public String backendIdOf(String serverId) {
    return policy.backendIdForEphemeralServer(context, serverId);
  }

  /** Returns the bouncer that this network belongs to, or null if it is unknown. */
  public String originOf(String backendId, String serverId) {
    return policy.originForServer(context, backendId, serverId);
  }
}

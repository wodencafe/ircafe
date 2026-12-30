package cafe.woden.ircclient.ui.servertree.policy;

import static cafe.woden.ircclient.util.Ircv3CapabilityNames.SOJU_BOUNCER_NETWORKS;
import static cafe.woden.ircclient.util.Ircv3CapabilityNames.ZNC_PLAYBACK;

import cafe.woden.ircclient.app.api.ConnectionState;
import cafe.woden.ircclient.ui.servertree.ServerTreeConventions;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeBouncerServers;
import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.function.Function;
import org.jmolecules.architecture.layered.InterfaceLayer;
import org.springframework.stereotype.Component;

/** Encapsulates bouncer-detach eligibility policy for server/channel actions. */
@InterfaceLayer
@Component
public final class ServerTreeBouncerDetachPolicy {

  public interface Context {
    boolean isBouncerControlServer(String serverId);

    ConnectionState connectionStateForServer(String serverId);

    String backendIdForEphemeralServer(String serverId);

    boolean hasBouncerCapability(String serverId, String capability);
  }

  public static Context context(
      ServerTreeBouncerServers bouncerServers,
      Function<String, ConnectionState> connectionStateForServer,
      Function<String, String> backendIdForEphemeralServer,
      BiPredicate<String, String> hasBouncerCapability) {
    Objects.requireNonNull(bouncerServers, "bouncerServers");
    Objects.requireNonNull(connectionStateForServer, "connectionStateForServer");
    Objects.requireNonNull(backendIdForEphemeralServer, "backendIdForEphemeralServer");
    Objects.requireNonNull(hasBouncerCapability, "hasBouncerCapability");
    return new Context() {
      @Override
      public boolean isBouncerControlServer(String serverId) {
        return bouncerServers.isControlServer(serverId);
      }

      @Override
      public ConnectionState connectionStateForServer(String serverId) {
        return connectionStateForServer.apply(serverId);
      }

      @Override
      public String backendIdForEphemeralServer(String serverId) {
        return backendIdForEphemeralServer.apply(serverId);
      }

      @Override
      public boolean hasBouncerCapability(String serverId, String capability) {
        return hasBouncerCapability.test(serverId, capability);
      }
    };
  }

  public boolean supportsBouncerDetach(Context context, String serverId) {
    Objects.requireNonNull(context, "context");
    String sid = normalize(serverId);
    if (sid.isEmpty()) return false;
    if (context.connectionStateForServer(sid) != ConnectionState.CONNECTED) {
      return false;
    }
    String ephemeralBackendId = normalizeBackendId(context.backendIdForEphemeralServer(sid));
    if (!ephemeralBackendId.isEmpty() || context.isBouncerControlServer(sid)) {
      return true;
    }
    return context.hasBouncerCapability(sid, SOJU_BOUNCER_NETWORKS)
        || context.hasBouncerCapability(sid, ZNC_PLAYBACK);
  }

  private static String normalize(String value) {
    return ServerTreeConventions.normalize(value);
  }

  private static String normalizeBackendId(String value) {
    return Objects.toString(value, "").trim().toLowerCase(java.util.Locale.ROOT);
  }
}

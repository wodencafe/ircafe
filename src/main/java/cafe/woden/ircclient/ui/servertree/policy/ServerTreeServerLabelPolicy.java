package cafe.woden.ircclient.ui.servertree.policy;

import cafe.woden.ircclient.ui.servertree.ServerTreeBouncerBackends;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeBouncerAutoConnect;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeBouncerServers;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jmolecules.architecture.layered.InterfaceLayer;
import org.springframework.stereotype.Component;

/** Encapsulates display-label and ephemeral server badge policy. */
@InterfaceLayer
@Component
public final class ServerTreeServerLabelPolicy {

  public interface Context {
    String displayNameForServer(String serverId);

    boolean isEphemeralServer(String backendId, String serverId);

    String mappedOriginForServer(String serverId);

    boolean isAutoConnectEnabled(String backendId, String originId, String networkKey);
  }

  public static Context context(
      Map<String, String> serverDisplayNames,
      Set<String> ephemeralServerIds,
      ServerTreeBouncerServers bouncerServers,
      ServerTreeBouncerAutoConnect bouncerAutoConnect) {
    Objects.requireNonNull(serverDisplayNames, "serverDisplayNames");
    Objects.requireNonNull(ephemeralServerIds, "ephemeralServerIds");
    Objects.requireNonNull(bouncerServers, "bouncerServers");
    Objects.requireNonNull(bouncerAutoConnect, "bouncerAutoConnect");
    return new Context() {
      @Override
      public String displayNameForServer(String serverId) {
        String id = normalize(serverId);
        return serverDisplayNames.getOrDefault(id, id);
      }

      @Override
      public boolean isEphemeralServer(String backendId, String serverId) {
        String id = normalize(serverId);
        String prefix = normalize(ServerTreeBouncerBackends.prefixFor(backendId));
        return !id.isEmpty()
            && !prefix.isEmpty()
            && id.startsWith(prefix)
            && ephemeralServerIds.contains(id);
      }

      @Override
      public String mappedOriginForServer(String serverId) {
        return bouncerServers.originOf(serverId);
      }

      @Override
      public boolean isAutoConnectEnabled(String backendId, String originId, String networkKey) {
        return bouncerAutoConnect.isEnabled(backendId, originId, networkKey);
      }
    };
  }

  public String prettyServerLabel(Context context, String serverId) {
    Objects.requireNonNull(context, "context");
    String id = normalize(serverId);
    if (id.isEmpty()) return id;

    String display = context.displayNameForServer(id);
    String backendId = backendIdForEphemeralServer(context, id);
    if (backendId == null || backendId.isBlank()) {
      return display;
    }
    String origin = originForServer(context, backendId, id);
    if (origin != null
        && !origin.isBlank()
        && context.isAutoConnectEnabled(backendId, origin, display)) {
      return display + " (auto)";
    }
    return display;
  }

  public String backendIdForEphemeralServer(Context context, String serverId) {
    Objects.requireNonNull(context, "context");
    for (String backendId : ServerTreeBouncerBackends.orderedIds()) {
      if (isEphemeralServer(context, backendId, serverId)) {
        return backendId;
      }
    }
    return null;
  }

  public boolean isEphemeralServer(Context context, String backendId, String serverId) {
    Objects.requireNonNull(context, "context");
    return context.isEphemeralServer(backendId, serverId);
  }

  public String originForServer(Context context, String backendId, String serverId) {
    Objects.requireNonNull(context, "context");
    String id = normalize(serverId);
    if (id.isEmpty()) return null;
    String origin = context.mappedOriginForServer(id);
    if (origin != null && !origin.isBlank()) {
      return origin;
    }
    return parseOrigin(id, ServerTreeBouncerBackends.prefixFor(backendId));
  }

  private static String parseOrigin(String serverId, String prefix) {
    String id = normalize(serverId);
    String p = normalize(prefix);
    if (id.isEmpty() || p.isEmpty() || !id.startsWith(p)) return null;
    int start = p.length();
    int nextColon = id.indexOf(':', start);
    if (nextColon <= start) return null;
    String origin = id.substring(start, nextColon).trim();
    return origin.isEmpty() ? null : origin;
  }

  private static String normalize(String value) {
    return Objects.toString(value, "").trim();
  }
}

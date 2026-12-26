package cafe.woden.ircclient.state.internal;

import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.state.api.ModeRoutingPort;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import org.jmolecules.architecture.layered.ApplicationLayer;
import org.springframework.stereotype.Component;

/**
 * Tracks pending MODE queries so inbound mode summaries (e.g., numeric 324) can be routed back to
 * the tab where the query originated.
 */
@Component
@ApplicationLayer
public class ModeRoutingState implements ModeRoutingPort {

  private final ConcurrentHashMap<ModeKey, TargetRef> pendingModeTargets =
      new ConcurrentHashMap<>();

  public void putPendingModeTarget(String serverId, String channel, TargetRef target) {
    if (target == null) return;
    pendingModeTargets.put(ModeKey.of(serverId, channel), target);
  }

  public TargetRef removePendingModeTarget(String serverId, String channel) {
    return pendingModeTargets.remove(ModeKey.of(serverId, channel));
  }

  public TargetRef getPendingModeTarget(String serverId, String channel) {
    return pendingModeTargets.get(ModeKey.of(serverId, channel));
  }

  public void clearServer(String serverId) {
    String sid = normalizeServer(serverId);
    pendingModeTargets.keySet().removeIf(k -> Objects.equals(k.serverId, sid));
  }

  private static String normalizeServer(String serverId) {
    return (serverId == null) ? "" : serverId.trim();
  }

  private record ModeKey(String serverId, String channelLower) {
    ModeKey {
      serverId = normalizeServer(serverId);
      channelLower = (channelLower == null) ? "" : channelLower.trim().toLowerCase(Locale.ROOT);
    }

    static ModeKey of(String serverId, String channel) {
      return new ModeKey(serverId, channel);
    }
  }
}

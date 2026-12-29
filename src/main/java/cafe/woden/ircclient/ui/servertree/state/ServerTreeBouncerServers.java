package cafe.woden.ircclient.ui.servertree.state;

import cafe.woden.ircclient.ui.servertree.ServerTreeConventions;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Knows which servers are bouncers and which bouncer each discovered network belongs to.
 *
 * <p>Used on the EDT only.
 */
public final class ServerTreeBouncerServers {

  private final Set<String> controlServerIds = new HashSet<>();
  private final Map<String, String> originByServerId = new HashMap<>();

  /** Tells whether a server is a bouncer that discovered networks belong to. */
  public boolean isControlServer(String serverId) {
    return controlServerIds.contains(ServerTreeConventions.normalize(serverId));
  }

  /** Returns a copy, so it stays the same when the servers are replaced. */
  public Set<String> controlServerIds() {
    return Set.copyOf(controlServerIds);
  }

  public void replaceControlServers(Set<String> serverIds) {
    Set<String> next = Set.copyOf(serverIds);
    controlServerIds.clear();
    controlServerIds.addAll(next);
  }

  public void removeControlServer(String serverId) {
    controlServerIds.remove(ServerTreeConventions.normalize(serverId));
  }

  /** Returns the bouncer that a discovered network belongs to, or null if it isn't known. */
  public String originOf(String serverId) {
    return originByServerId.get(ServerTreeConventions.normalize(serverId));
  }

  /** Replaces the known networks, given as network server id to bouncer server id. */
  public void replaceOrigins(Map<String, String> nextOriginByServerId) {
    Map<String, String> next = Map.copyOf(nextOriginByServerId);
    originByServerId.clear();
    originByServerId.putAll(next);
  }
}

package cafe.woden.ircclient.ui.servertree.resolver;

import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.config.api.ServerCatalogPort;
import cafe.woden.ircclient.config.api.ServerEntry;
import cafe.woden.ircclient.ui.backend.BackendUiProfileProvider;
import cafe.woden.ircclient.ui.servertree.ServerTreeConventions;

/** Tells which backend a server uses. */
public final class ServerTreeServerBackends {

  private final BackendUiProfileProvider profiles;
  private final ServerCatalogPort serverCatalog;

  /**
   * @param profiles may be null; then servers have no backend id or name, and only the catalog
   *     tells which ones are Quassel servers
   * @param serverCatalog may be null
   */
  public ServerTreeServerBackends(
      BackendUiProfileProvider profiles, ServerCatalogPort serverCatalog) {
    this.profiles = profiles;
    this.serverCatalog = serverCatalog;
  }

  /** Returns the backend's id, or an empty string if it isn't known. */
  public String backendId(String serverId) {
    return profiles == null ? "" : profiles.backendIdForServer(serverId);
  }

  /** Returns the backend's name to show, or an empty string if it isn't known. */
  public String displayName(String serverId) {
    return profiles == null ? "" : profiles.backendDisplayNameForServer(serverId);
  }

  public boolean isQuassel(String serverId) {
    String sid = ServerTreeConventions.normalizeServerId(serverId);
    if (sid.isEmpty()) return false;
    if (profiles != null) return profiles.supportsQuasselCoreCommands(sid);
    if (serverCatalog == null) return false;
    return serverCatalog
        .findEntry(sid)
        .map(ServerEntry::server)
        .map(server -> IrcProperties.Server.Backend.QUASSEL_CORE.token().equals(server.backendId()))
        .orElse(false);
  }
}

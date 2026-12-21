package cafe.woden.ircclient.config.api;

import cafe.woden.ircclient.config.IrcProperties;
import io.reactivex.rxjava3.core.Flowable;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** The persisted servers, and the changes callers may make to them. */
@SecondaryPort
@ApplicationLayer
public interface ServerRegistryPort {

  Set<String> serverIds();

  Map<String, IrcProperties.Server> byId();

  List<IrcProperties.Server> servers();

  Optional<IrcProperties.Server> find(String serverId);

  IrcProperties.Server require(String serverId);

  boolean containsId(String serverId);

  Flowable<List<IrcProperties.Server>> updates();

  void setAll(List<IrcProperties.Server> servers);

  void upsert(IrcProperties.Server server);

  void remove(String serverId);

  /**
   * Updates the in-memory auto-join list for an existing persisted server without rewriting the
   * runtime config file.
   *
   * <p>This is used after runtime config mutations that already persisted the authoritative
   * auto-join override on disk; reconnect logic needs the in-process registry view refreshed too.
   */
  void syncRuntimeAutoJoin(String serverId, List<String> autoJoin);
}

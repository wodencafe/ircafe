package cafe.woden.ircclient.config.api;

import cafe.woden.ircclient.config.IrcProperties;
import io.reactivex.rxjava3.core.Flowable;
import java.util.List;
import java.util.Optional;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Read-only view over every server available at runtime, persisted and ephemeral. */
@SecondaryPort
@ApplicationLayer
public interface ServerCatalogPort {

  Optional<IrcProperties.Server> find(String serverId);

  IrcProperties.Server require(String serverId);

  boolean containsId(String serverId);

  Optional<ServerEntry> findEntry(String serverId);

  ServerEntry requireEntry(String serverId);

  /** Snapshot list of all servers (persisted + ephemeral). */
  List<ServerEntry> entries();

  /** Reactive stream of all servers (persisted + ephemeral). */
  Flowable<List<ServerEntry>> updates();
}

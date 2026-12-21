package cafe.woden.ircclient.config.api;

import cafe.woden.ircclient.config.IrcProperties;
import io.reactivex.rxjava3.core.Flowable;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Servers that exist only for this session, such as networks discovered on a bouncer. */
@SecondaryPort
@ApplicationLayer
public interface EphemeralServerRegistryPort {

  Flowable<List<ServerEntry>> updates();

  List<ServerEntry> entries();

  List<IrcProperties.Server> servers();

  Set<String> serverIds();

  Optional<IrcProperties.Server> find(String serverId);

  IrcProperties.Server require(String serverId);

  boolean containsId(String serverId);

  Optional<String> originOf(String serverId);

  void upsert(IrcProperties.Server server, String originId);

  void remove(String serverId);

  void removeByOrigin(String originId);

  void clear();
}

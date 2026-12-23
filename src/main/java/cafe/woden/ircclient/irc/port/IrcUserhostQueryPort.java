package cafe.woden.ircclient.irc.port;

import java.util.Collection;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Queues rate-limited USERHOST lookups for a server. */
@SecondaryPort
@ApplicationLayer
public interface IrcUserhostQueryPort {

  void clearServer(String serverId);

  void enqueue(String serverId, Collection<String> nicks);
}

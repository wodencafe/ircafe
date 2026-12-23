package cafe.woden.ircclient.app.api;

import org.jmolecules.architecture.hexagonal.PrimaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Availability of server-side chat history for a server. */
@ApplicationLayer
@PrimaryPort
public interface ChatHistoryFeaturePort {

  boolean isAvailable(String serverId);

  boolean isRemoteHistoryAvailable(String serverId);

  boolean isZncPlaybackAvailable(String serverId);
}

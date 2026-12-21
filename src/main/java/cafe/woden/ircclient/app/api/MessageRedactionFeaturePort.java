package cafe.woden.ircclient.app.api;

import org.jmolecules.architecture.hexagonal.PrimaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Availability of IRCv3 message redaction for a server. */
@ApplicationLayer
@PrimaryPort
public interface MessageRedactionFeaturePort {

  boolean isAvailable(String serverId);
}

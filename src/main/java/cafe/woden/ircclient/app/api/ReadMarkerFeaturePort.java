package cafe.woden.ircclient.app.api;

import io.reactivex.rxjava3.core.Completable;
import java.time.Instant;
import org.jmolecules.architecture.hexagonal.PrimaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Availability and sending of IRCv3 read markers. */
@ApplicationLayer
@PrimaryPort
public interface ReadMarkerFeaturePort {

  boolean isAvailable(String serverId);

  boolean matchesCapabilityName(String capability);

  Completable send(String serverId, String target, Instant markerAt);
}

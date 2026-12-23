package cafe.woden.ircclient.bouncer.api;

import cafe.woden.ircclient.bouncer.spi.BouncerNetworkMappingStrategy;
import java.util.Set;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** The bouncer backends available at runtime, built in or contributed by plugins. */
@ApplicationLayer
@SecondaryPort
public interface BouncerBackendsPort {

  Set<String> backendIds();

  /** Returns the backend's mapping strategy, or a placeholder that reports it as missing. */
  BouncerNetworkMappingStrategy mappingStrategyOrMissing(String backendId);
}

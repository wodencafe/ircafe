package cafe.woden.ircclient.app.api;

import org.jmolecules.architecture.hexagonal.PrimaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Starts the orderly shutdown of the application. */
@ApplicationLayer
@PrimaryPort
public interface ApplicationShutdownPort {

  /** Shuts the application down; repeated calls are ignored. */
  void shutdown();
}

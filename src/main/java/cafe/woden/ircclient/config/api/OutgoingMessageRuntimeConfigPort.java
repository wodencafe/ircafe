package cafe.woden.ircclient.config.api;

import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Stores preferences for locally rendered outgoing message lines. */
@SecondaryPort
@ApplicationLayer
public interface OutgoingMessageRuntimeConfigPort {
  void rememberClientLineColorEnabled(boolean enabled);

  void rememberClientLineColor(String hex);

  void rememberOutgoingDeliveryIndicatorsEnabled(boolean enabled);
}

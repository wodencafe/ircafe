package cafe.woden.ircclient.notify.api.pushy;

import cafe.woden.ircclient.config.properties.PushyProperties;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** The current Pushy notification settings. */
@ApplicationLayer
@SecondaryPort
public interface PushySettingsPort {

  PushyProperties get();

  void set(PushyProperties next);
}

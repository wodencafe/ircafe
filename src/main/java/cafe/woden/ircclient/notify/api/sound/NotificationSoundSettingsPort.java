package cafe.woden.ircclient.notify.api.sound;

import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** The current notification sound settings. */
@ApplicationLayer
@SecondaryPort
public interface NotificationSoundSettingsPort {

  NotificationSoundSettings get();

  void set(NotificationSoundSettings next);
}

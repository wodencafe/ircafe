package cafe.woden.ircclient.notify.sound;

import cafe.woden.ircclient.config.properties.UiProperties;
import cafe.woden.ircclient.model.BuiltInSound;
import cafe.woden.ircclient.notify.api.sound.NotificationSoundSettings;
import cafe.woden.ircclient.notify.api.sound.NotificationSoundSettingsPolicy;
import cafe.woden.ircclient.notify.api.sound.NotificationSoundSettingsPort;
import cafe.woden.ircclient.notify.api.sound.NotificationSoundSettingsValues;
import cafe.woden.ircclient.util.ObservableSettings;
import org.jmolecules.architecture.layered.ApplicationLayer;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

@Component
@Lazy
@ApplicationLayer
public class NotificationSoundSettingsBus extends ObservableSettings<NotificationSoundSettings>
    implements NotificationSoundSettingsPort {

  public NotificationSoundSettingsBus(UiProperties props) {
    super(initialSettings(props));
  }

  private static NotificationSoundSettings initialSettings(UiProperties props) {
    UiProperties.Tray tray = props != null ? props.tray() : null;
    NotificationSoundSettingsValues seed =
        NotificationSoundSettingsPolicy.seed(
            tray != null ? tray.notificationSoundsEnabled() : null,
            tray != null ? tray.notificationSound() : null,
            tray != null ? tray.notificationSoundUseCustom() : null,
            tray != null ? tray.notificationSoundCustomPath() : null,
            BuiltInSound.NOTIF_1.name());

    return new NotificationSoundSettings(
        seed.enabled(), seed.soundId(), seed.useCustom(), seed.customPath());
  }
}

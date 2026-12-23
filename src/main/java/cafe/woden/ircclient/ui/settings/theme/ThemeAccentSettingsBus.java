package cafe.woden.ircclient.ui.settings.theme;

import cafe.woden.ircclient.config.properties.UiProperties;
import org.jmolecules.architecture.layered.InterfaceLayer;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

@Component
@InterfaceLayer
@Lazy
public class ThemeAccentSettingsBus {

  private volatile ThemeAccentSettings current;

  public ThemeAccentSettingsBus(UiProperties props) {
    String accent = props != null ? props.accentColor() : null;
    int strength = props != null && props.accentStrength() != null ? props.accentStrength() : 70;
    boolean automatic =
        props != null && UiProperties.ACCENT_MODE_AUTOMATIC.equals(props.accentMode());
    this.current =
        automatic
            ? ThemeAccentSettings.automaticDefault()
            : new ThemeAccentSettings(accent, strength);
  }

  public ThemeAccentSettings get() {
    return current;
  }

  public void set(ThemeAccentSettings next) {
    this.current = next != null ? next : new ThemeAccentSettings(null, 70);
  }
}

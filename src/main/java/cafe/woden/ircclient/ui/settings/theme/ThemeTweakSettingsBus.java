package cafe.woden.ircclient.ui.settings.theme;

import cafe.woden.ircclient.config.properties.UiProperties;
import org.jmolecules.architecture.layered.InterfaceLayer;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

@Component
@InterfaceLayer
@Lazy
public class ThemeTweakSettingsBus {

  private volatile ThemeTweakSettings current;

  public ThemeTweakSettingsBus(UiProperties props) {
    String density = props != null ? props.density() : null;
    Integer radius = props != null ? props.cornerRadius() : null;
    boolean uiFontOverrideEnabled =
        props != null && props.uiFontOverrideEnabled() != null && props.uiFontOverrideEnabled();
    String uiFontFamily = props != null ? props.uiFontFamily() : null;
    Integer uiFontSize = props != null ? props.uiFontSize() : null;

    ThemeTweakSettings.ThemeDensity d = ThemeTweakSettings.ThemeDensity.from(density);
    int r = radius != null ? radius : 10;
    int fs = uiFontSize != null ? uiFontSize : ThemeTweakSettings.DEFAULT_UI_FONT_SIZE;

    this.current = new ThemeTweakSettings(d, r, uiFontOverrideEnabled, uiFontFamily, fs);
  }

  public ThemeTweakSettings get() {
    return current;
  }

  public void set(ThemeTweakSettings next) {
    this.current =
        next != null ? next : new ThemeTweakSettings(ThemeTweakSettings.ThemeDensity.AUTO, 10);
  }
}

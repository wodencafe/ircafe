package cafe.woden.ircclient.ui.chat;

import cafe.woden.ircclient.config.properties.UiProperties;
import cafe.woden.ircclient.util.ObservableSettings;
import org.jmolecules.architecture.layered.InterfaceLayer;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

@Component
@InterfaceLayer
@Lazy
public class NickColorSettingsBus extends ObservableSettings<NickColorSettings> {

  public NickColorSettingsBus(UiProperties props) {
    super(initialSettings(props));
  }

  private static NickColorSettings initialSettings(UiProperties props) {
    Boolean en = (props != null) ? props.nickColoringEnabled() : null;
    boolean enabled = (en == null) || Boolean.TRUE.equals(en);

    double mc = (props != null) ? props.nickColorMinContrast() : 3.0;
    if (mc <= 0) mc = 3.0;

    return new NickColorSettings(enabled, mc);
  }
}

package cafe.woden.ircclient.notify.pushy;

import cafe.woden.ircclient.config.properties.PushyProperties;
import cafe.woden.ircclient.notify.api.pushy.PushySettingsPort;
import org.jmolecules.architecture.layered.ApplicationLayer;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

@Component
@Lazy
@ApplicationLayer
public class PushySettingsBus implements PushySettingsPort {

  private volatile PushyProperties current;

  public PushySettingsBus(PushyProperties properties) {
    this.current = sanitize(properties);
  }

  @Override
  public PushyProperties get() {
    return current;
  }

  @Override
  public void set(PushyProperties next) {
    this.current = sanitize(next);
  }

  private static PushyProperties sanitize(PushyProperties value) {
    if (value != null) return value;
    return new PushyProperties(false, null, null, null, null, null, null, null);
  }
}

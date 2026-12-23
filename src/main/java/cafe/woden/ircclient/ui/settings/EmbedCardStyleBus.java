package cafe.woden.ircclient.ui.settings;

import cafe.woden.ircclient.config.properties.UiProperties;
import org.jmolecules.architecture.layered.InterfaceLayer;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/** Mutable runtime holder for the selected embed card style preset. */
@Component
@InterfaceLayer
@Lazy
public class EmbedCardStyleBus {

  private volatile EmbedCardStyle current;

  public EmbedCardStyleBus(UiProperties props) {
    this.current = EmbedCardStyle.fromToken(props != null ? props.embedCardStyle() : null);
  }

  public EmbedCardStyle get() {
    return current;
  }

  public void set(EmbedCardStyle next) {
    this.current = next != null ? next : EmbedCardStyle.DEFAULT;
  }
}

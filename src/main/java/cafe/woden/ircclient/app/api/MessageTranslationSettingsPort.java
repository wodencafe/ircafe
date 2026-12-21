package cafe.woden.ircclient.app.api;

import cafe.woden.ircclient.config.IrcProperties;
import java.beans.PropertyChangeListener;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** The current message translation settings. */
@ApplicationLayer
@SecondaryPort
public interface MessageTranslationSettingsPort {

  /** Property name of the change events listeners receive. */
  String PROP_TRANSLATION_SETTINGS = "translationSettings";

  IrcProperties.Client.Translation get();

  void set(IrcProperties.Client.Translation next);

  void addListener(PropertyChangeListener listener);

  void removeListener(PropertyChangeListener listener);
}

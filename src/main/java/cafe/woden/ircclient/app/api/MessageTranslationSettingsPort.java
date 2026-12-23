package cafe.woden.ircclient.app.api;

import cafe.woden.ircclient.config.IrcProperties;
import java.util.function.Consumer;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** The current message translation settings. */
@ApplicationLayer
@SecondaryPort
public interface MessageTranslationSettingsPort {

  IrcProperties.Client.Translation get();

  void set(IrcProperties.Client.Translation next);

  /** Registers a listener that receives each new value on the thread that set it. */
  void addListener(Consumer<? super IrcProperties.Client.Translation> listener);

  void removeListener(Consumer<? super IrcProperties.Client.Translation> listener);
}

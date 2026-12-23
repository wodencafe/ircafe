package cafe.woden.ircclient.app.api;

import io.reactivex.rxjava3.disposables.Disposable;
import java.util.function.Consumer;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** App-owned read/listen contract for UI settings consumed by application services. */
@SecondaryPort
@ApplicationLayer
public interface UiSettingsPort {

  UiSettingsSnapshot get();

  /**
   * Calls the listener with each new snapshot, on the thread that changed the settings, until the
   * returned handle is disposed.
   */
  Disposable onChange(Consumer<? super UiSettingsSnapshot> listener);
}

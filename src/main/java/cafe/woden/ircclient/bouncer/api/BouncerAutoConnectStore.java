package cafe.woden.ircclient.bouncer.api;

import io.reactivex.rxjava3.core.Flowable;
import java.util.Map;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Shared contract for bouncer network auto-connect preferences. */
@ApplicationLayer
public interface BouncerAutoConnectStore {

  /** Bean name of the store for bouncers without a backend-specific one. */
  String GENERIC_BEAN_NAME = "genericBouncerAutoConnectStore";

  /** Emits the full rule set, keyed by bouncer server id then network name, on every change. */
  Flowable<Map<String, Map<String, Boolean>>> updates();

  boolean isEnabled(String bouncerServerId, String networkName);

  void setEnabled(String bouncerServerId, String networkName, boolean enable);
}

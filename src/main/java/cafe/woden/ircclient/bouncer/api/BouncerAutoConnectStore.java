package cafe.woden.ircclient.bouncer.api;

import io.reactivex.rxjava3.core.Flowable;
import java.util.Map;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Shared contract for bouncer network auto-connect preferences. */
@ApplicationLayer
public interface BouncerAutoConnectStore {

  /** The bouncer backend whose networks this store holds preferences for, e.g. {@code soju}. */
  String backendId();

  /** Emits the full rule set, keyed by bouncer server id then network name, on every change. */
  Flowable<Map<String, Map<String, Boolean>>> updates();

  boolean isEnabled(String bouncerServerId, String networkName);

  void setEnabled(String bouncerServerId, String networkName, boolean enable);
}

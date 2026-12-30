package cafe.woden.ircclient.ui.servertree.state;

import cafe.woden.ircclient.bouncer.api.BouncerAutoConnectStore;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Finds the right bouncer backend's store for a network's auto-connect setting. */
public final class ServerTreeBouncerAutoConnect {

  private final Map<String, BouncerAutoConnectStore> storesByBackendId = new LinkedHashMap<>();

  /** Keeps the first store for each backend; stores without a backend id are left out. */
  public ServerTreeBouncerAutoConnect(List<BouncerAutoConnectStore> stores) {
    if (stores == null) return;
    for (BouncerAutoConnectStore store : stores) {
      if (store == null) continue;
      String backendId = backendKey(store.backendId());
      if (!backendId.isEmpty()) storesByBackendId.putIfAbsent(backendId, store);
    }
  }

  /** Returns a read-only view, keyed by lower-case backend id. */
  public Map<String, BouncerAutoConnectStore> storesByBackendId() {
    return Collections.unmodifiableMap(storesByBackendId);
  }

  /**
   * Tells whether a network connects by itself once its bouncer is connected.
   *
   * @param networkName the network's plain name, not its label in the tree
   */
  public boolean isEnabled(String backendId, String originId, String networkName) {
    BouncerAutoConnectStore store = storesByBackendId.get(backendKey(backendId));
    String origin = trim(originId);
    String network = trim(networkName);
    if (store == null || origin.isEmpty() || network.isEmpty()) return false;
    return store.isEnabled(origin, network);
  }

  /** Does nothing if the backend, bouncer or network isn't known. */
  public void setEnabled(String backendId, String originId, String networkName, boolean enabled) {
    BouncerAutoConnectStore store = storesByBackendId.get(backendKey(backendId));
    String origin = trim(originId);
    String network = trim(networkName);
    if (store == null || origin.isEmpty() || network.isEmpty()) return;
    store.setEnabled(origin, network, enabled);
  }

  private static String backendKey(String backendId) {
    return trim(backendId).toLowerCase(Locale.ROOT);
  }

  private static String trim(String value) {
    return Objects.toString(value, "").trim();
  }
}

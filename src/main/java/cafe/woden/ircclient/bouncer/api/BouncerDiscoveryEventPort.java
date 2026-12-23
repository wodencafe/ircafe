package cafe.woden.ircclient.bouncer.api;

import cafe.woden.ircclient.bouncer.spi.BouncerDiscoveredNetwork;
import org.jmolecules.architecture.hexagonal.PrimaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** App-facing ingress for backend-agnostic bouncer discovery events. */
@ApplicationLayer
@PrimaryPort
public interface BouncerDiscoveryEventPort {

  BouncerDiscoveryEventPort NO_OP =
      new BouncerDiscoveryEventPort() {
        @Override
        public void onNetworkDiscovered(BouncerDiscoveredNetwork network) {}

        @Override
        public void onOriginDisconnected(String backendId, String originServerId) {}
      };

  void onNetworkDiscovered(BouncerDiscoveredNetwork network);

  void onOriginDisconnected(String backendId, String originServerId);

  static BouncerDiscoveryEventPort noOp() {
    return NO_OP;
  }
}

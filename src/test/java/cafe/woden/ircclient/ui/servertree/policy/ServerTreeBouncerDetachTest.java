package cafe.woden.ircclient.ui.servertree.policy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cafe.woden.ircclient.app.api.ConnectionState;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeBouncerAutoConnect;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeBouncerServers;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeRuntimeState;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ServerTreeBouncerDetachTest {

  private final ServerTreeBouncerServers bouncers = new ServerTreeBouncerServers();
  private final ServerTreeRuntimeState runtimeState = new ServerTreeRuntimeState(16, __ -> {});
  private final ServerTreeBouncerDetach detach =
      new ServerTreeBouncerDetach(
          new ServerTreeBouncerDetachPolicy(),
          bouncers,
          runtimeState,
          new ServerTreeServerLabels(
              new ServerTreeServerLabelPolicy(),
              Map.of(),
              Set.of("soju:work:libera"),
              bouncers,
              new ServerTreeBouncerAutoConnect(null)));

  @Test
  void supportsBouncersAndTheirNetworksWhileConnected() {
    bouncers.replaceControlServers(Set.of("work"));
    assertFalse(detach.isSupported("work"));
    assertFalse(detach.isSupported("soju:work:libera"));

    connect("work", "soju:work:libera", "home");

    assertTrue(detach.isSupported("work"));
    assertTrue(detach.isSupported("soju:work:libera"));
    assertFalse(detach.isSupported("home"));
  }

  @Test
  void supportsServersThatOfferABouncerCapability() {
    connect("home");
    runtimeState.setServerIrcv3Capability("home", "server-time", "ACK", true);
    assertFalse(detach.isSupported("home"));

    runtimeState.setServerIrcv3Capability("home", "znc.in/playback", "LS", false);
    assertTrue(detach.isSupported("home"));
  }

  private void connect(String... serverIds) {
    for (String serverId : serverIds) {
      runtimeState.setServerConnectionState(serverId, ConnectionState.CONNECTED);
    }
  }
}

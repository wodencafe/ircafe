package cafe.woden.ircclient.ui.servertree.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import cafe.woden.ircclient.ui.servertree.ServerTreeBouncerBackends;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeBouncerAutoConnect;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeBouncerServers;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ServerTreeServerLabelsTest {

  private static final String NETWORK = "soju:work:libera";

  private final ServerTreeBouncerServers bouncerServers = new ServerTreeBouncerServers();
  private final ServerTreeServerLabels labels =
      new ServerTreeServerLabels(
          new ServerTreeServerLabelPolicy(),
          Map.of(NETWORK, "Libera"),
          Set.of(NETWORK),
          bouncerServers,
          new ServerTreeBouncerAutoConnect(null));

  @Test
  void namesServersByTheirDisplayName() {
    assertEquals("Libera", labels.label(" " + NETWORK + " "));
    assertEquals("oftc", labels.label("oftc"));
    assertEquals("", labels.label(null));
  }

  @Test
  void knowsWhichBouncerANetworkComesFrom() {
    assertEquals(ServerTreeBouncerBackends.SOJU, labels.backendIdOf(NETWORK));
    assertNull(labels.backendIdOf("oftc"));

    assertEquals("work", labels.originOf(ServerTreeBouncerBackends.SOJU, NETWORK));
    bouncerServers.replaceOrigins(Map.of(NETWORK, "home"));
    assertEquals("home", labels.originOf(ServerTreeBouncerBackends.SOJU, NETWORK));
    assertNull(labels.originOf(ServerTreeBouncerBackends.SOJU, "oftc"));
  }
}

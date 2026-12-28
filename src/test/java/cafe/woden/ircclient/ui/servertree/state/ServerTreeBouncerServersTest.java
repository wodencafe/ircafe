package cafe.woden.ircclient.ui.servertree.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ServerTreeBouncerServersTest {

  private final ServerTreeBouncerServers servers = new ServerTreeBouncerServers();

  @Test
  void knowsWhichServersAreBouncers() {
    servers.replaceControlServers(Set.of("work", "home"));
    Set<String> before = servers.controlServerIds();

    assertTrue(servers.isControlServer(" work "));
    assertFalse(servers.isControlServer("libera"));
    assertFalse(servers.isControlServer(null));

    servers.removeControlServer("work");
    assertFalse(servers.isControlServer("work"));

    servers.replaceControlServers(Set.of("office"));
    assertEquals(Set.of("office"), servers.controlServerIds());
    assertEquals(Set.of("work", "home"), before);
  }

  @Test
  void knowsWhichBouncerANetworkBelongsTo() {
    servers.replaceOrigins(Map.of("soju:work:libera", "work"));
    assertEquals("work", servers.originOf(" soju:work:libera "));
    assertNull(servers.originOf("libera"));
    assertNull(servers.originOf(null));

    servers.replaceOrigins(Map.of("znc:home:oftc", "home"));
    assertNull(servers.originOf("soju:work:libera"));
    assertEquals("home", servers.originOf("znc:home:oftc"));
  }
}

package cafe.woden.ircclient.ui.servertree.state;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ServerTreeRuntimeStateTest {

  private final ServerTreeRuntimeState state = new ServerTreeRuntimeState(16, __ -> {});

  @Test
  void offersCapabilitiesUntilTheServerRemovesThem() {
    state.setServerIrcv3Capability("libera", "available", "LS", false);
    state.setServerIrcv3Capability("libera", "enabled", "ACK", true);
    state.setServerIrcv3Capability("libera", "disabled", "ACK", false);

    assertTrue(state.offersCapability("libera", "available"));
    assertTrue(state.offersCapability(" libera ", " ENABLED "));
    assertTrue(state.offersCapability("libera", "disabled"));

    state.setServerIrcv3Capability("libera", "enabled", "DEL", false);
    assertFalse(state.offersCapability("libera", "enabled"));
  }

  @Test
  void offersNothingForUnknownServersAndNames() {
    state.setServerIrcv3Capability("libera", "available", "LS", false);

    assertFalse(state.offersCapability("libera", "other"));
    assertFalse(state.offersCapability("libera", null));
    assertFalse(state.offersCapability(null, "available"));
    assertFalse(state.offersCapability("oftc", "available"));
    assertNull(state.metadataForServerIfPresent("oftc"));
  }
}

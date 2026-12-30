package cafe.woden.ircclient.ui.servertree.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.bouncer.api.BouncerAutoConnectStore;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ServerTreeBouncerAutoConnectTest {

  private final BouncerAutoConnectStore soju = store(" Soju ");
  private final BouncerAutoConnectStore znc = store("znc");

  @Test
  void usesTheStoreOfTheNetworksBackend() {
    when(soju.isEnabled("work", "libera")).thenReturn(true);
    ServerTreeBouncerAutoConnect autoConnect = new ServerTreeBouncerAutoConnect(List.of(soju, znc));

    assertTrue(autoConnect.isEnabled("soju", "work", "libera"));
    assertTrue(autoConnect.isEnabled(" SOJU ", " work ", " libera "));
    assertFalse(autoConnect.isEnabled("znc", "work", "libera"));

    autoConnect.setEnabled("ZNC", " home ", " oftc ", true);
    verify(znc).setEnabled("home", "oftc", true);
    verify(soju, never()).setEnabled(any(), any(), anyBoolean());
  }

  @Test
  void ignoresUnknownBackendsBouncersAndNetworks() {
    when(soju.isEnabled(any(), any())).thenReturn(true);
    ServerTreeBouncerAutoConnect autoConnect = new ServerTreeBouncerAutoConnect(List.of(soju));

    assertFalse(autoConnect.isEnabled("znc", "work", "libera"));
    assertFalse(autoConnect.isEnabled(null, "work", "libera"));
    assertFalse(autoConnect.isEnabled("soju", null, "libera"));
    assertFalse(autoConnect.isEnabled("soju", "work", " "));

    autoConnect.setEnabled("znc", "work", "libera", true);
    autoConnect.setEnabled("soju", " ", "libera", true);
    autoConnect.setEnabled("soju", "work", null, true);
    verify(soju, never()).setEnabled(any(), any(), anyBoolean());
  }

  @Test
  void keepsTheFirstStoreForEachBackend() {
    List<BouncerAutoConnectStore> stores =
        Arrays.asList(soju, null, store(null), store(" "), store("soju"), znc);

    assertEquals(
        Map.of("soju", soju, "znc", znc),
        new ServerTreeBouncerAutoConnect(stores).storesByBackendId());
    assertEquals(Map.of(), new ServerTreeBouncerAutoConnect(null).storesByBackendId());
  }

  private static BouncerAutoConnectStore store(String backendId) {
    BouncerAutoConnectStore store = mock(BouncerAutoConnectStore.class);
    when(store.backendId()).thenReturn(backendId);
    return store;
  }
}

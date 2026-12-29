package cafe.woden.ircclient.ui.logviewer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class LogChannelOptionTest {

  @Test
  void mergesOpenAndLoggedChannelsWithOpenOnesFirst() {
    assertEquals(
        List.of(
            new LogChannelOption("#Zed", true, true),
            new LogChannelOption("&local", true, false),
            new LogChannelOption("#alpha", false, true),
            new LogChannelOption("#Beta", false, true)),
        LogChannelOption.merge(
            List.of("#Zed", " &local ", "alice"), Arrays.asList("#Beta", "#zed", null, "#alpha")));
  }

  @Test
  void readsChannelsFromAFilter() {
    assertEquals(Set.of("#a", "#b", "&c"), LogChannelOption.parseList(" #a, #b;bob\n&c #a"));
    assertEquals(Set.of(), LogChannelOption.parseList(""));
  }

  @Test
  void matchesWhenEveryWordIsInTheName() {
    LogChannelOption option = new LogChannelOption("#Java-Help", true, false);

    assertTrue(option.matches("  "));
    assertTrue(option.matches("HELP java"));
    assertFalse(option.matches("java python"));
  }
}

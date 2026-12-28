package cafe.woden.ircclient.ui.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cafe.woden.ircclient.ui.shell.MoonPhaseIcon.MoonPhase;
import org.junit.jupiter.api.Test;

class MemorySnapshotTest {

  private static final long MIB = 1024L * 1024L;

  @Test
  void describesUseAgainstTheMaximum() {
    MemorySnapshot snapshot = snapshot(512, 2048);

    assertEquals(25, snapshot.percentUsed());
    assertEquals("25.0%", snapshot.usageText());
    assertEquals("512.0 MiB", MemorySnapshot.toMib(snapshot.usedBytes()));
    assertEquals("2.00 GiB", MemorySnapshot.toGib(snapshot.maxBytes()));
  }

  @Test
  void hasNoPercentageWithoutAMaximum() {
    MemorySnapshot snapshot = snapshot(512, 0);

    assertEquals(-1, snapshot.percentUsed());
    assertEquals("n/a", snapshot.usageText());
    assertFalse(snapshot.isNearMax(50));
  }

  @Test
  void isNearTheMaximumFromTheChosenShare() {
    assertFalse(snapshot(94, 100).isNearMax(5));
    assertTrue(snapshot(95, 100).isNearMax(5));
  }

  @Test
  void moonFillsUpWithUseAndWarnsNearTheMaximum() {
    assertEquals(MoonPhase.EMPTY, MoonPhase.forUsage(0.04, false));
    assertEquals(MoonPhase.NEW, MoonPhase.forUsage(0.05, false));
    assertEquals(MoonPhase.WAXING_CRESCENT, MoonPhase.forUsage(0.25, false));
    assertEquals(MoonPhase.FIRST_QUARTER, MoonPhase.forUsage(0.45, false));
    assertEquals(MoonPhase.WAXING_GIBBOUS, MoonPhase.forUsage(0.65, false));
    assertEquals(MoonPhase.FULL, MoonPhase.forUsage(0.90, false));
    assertEquals(MoonPhase.WARNING, MoonPhase.forUsage(0.10, true));
  }

  private static MemorySnapshot snapshot(long usedMib, long maxMib) {
    return new MemorySnapshot(usedMib * MIB, usedMib * MIB, 0L, maxMib * MIB);
  }
}

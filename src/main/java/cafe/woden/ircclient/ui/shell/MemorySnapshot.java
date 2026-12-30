package cafe.woden.ircclient.ui.shell;

import java.util.Locale;

/**
 * The JVM's heap use at one moment.
 *
 * @param maxBytes the most the heap may grow to, or 0 if there is no known limit
 */
record MemorySnapshot(long usedBytes, long committedBytes, long freeBytes, long maxBytes) {

  static MemorySnapshot read() {
    Runtime runtime = Runtime.getRuntime();
    long committed = Math.max(0L, runtime.totalMemory());
    long free = Math.max(0L, runtime.freeMemory());
    long used = Math.max(0L, committed - free);
    long max = runtime.maxMemory();
    if (max == Long.MAX_VALUE || max <= 0L) {
      max = 0L;
    }
    return new MemorySnapshot(used, committed, free, max);
  }

  boolean hasMax() {
    return maxBytes > 0L;
  }

  /** Returns the used share of the maximum from 0 to 1, or 0 if there is no maximum. */
  double usageRatio() {
    return hasMax() ? usedBytes / (double) maxBytes : 0d;
  }

  /** Returns the used share of the maximum from 0 to 100, or -1 if there is no maximum. */
  int percentUsed() {
    if (!hasMax()) return -1;
    int percent = (int) Math.round((usedBytes * 100.0d) / maxBytes);
    return Math.max(0, Math.min(100, percent));
  }

  boolean isNearMax(int nearMaxPercent) {
    return hasMax() && usageRatio() >= Math.max(0d, (100d - nearMaxPercent) / 100d);
  }

  static String toMib(long bytes) {
    double mib = bytes / (double) (1024L * 1024L);
    return String.format(Locale.ROOT, "%.1f MiB", mib);
  }

  static String toGib(long bytes) {
    double gib = bytes / (double) (1024L * 1024L * 1024L);
    return String.format(Locale.ROOT, "%.2f GiB", gib);
  }

  /** Returns the used share of the maximum with one decimal, or "n/a" if there is no maximum. */
  String usageText() {
    if (!hasMax()) return "n/a";
    double pct = (usedBytes * 100.0d) / maxBytes;
    return String.format(Locale.ROOT, "%.1f%%", pct);
  }
}

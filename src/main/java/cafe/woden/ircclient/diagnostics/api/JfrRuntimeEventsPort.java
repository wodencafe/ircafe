package cafe.woden.ircclient.diagnostics.api;

import java.beans.PropertyChangeListener;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Controls the JFR runtime event stream and exposes its events, status and memory exports. */
@ApplicationLayer
@SecondaryPort
public interface JfrRuntimeEventsPort {

  /** Property name fired to state listeners whenever the status snapshot changes. */
  String PROP_STATE = "jfrRuntimeState";

  record StatusSnapshot(
      boolean enabled,
      boolean tableLoggingPaused,
      boolean streamActive,
      Instant lastCpuSampleAt,
      Double cpuJvmUserRatio,
      Double cpuJvmSystemRatio,
      Double cpuMachineTotalRatio,
      Instant lastRuntimeSampleAt,
      long runtimeUsedBytes,
      long runtimeCommittedBytes,
      long runtimeMaxBytes,
      int runtimeHeapPercent,
      int gcEventsInWindow,
      double gcEventsPerMinute,
      boolean gcAlert,
      Instant lastGcEventAt) {}

  record MemoryDiagnosticsExportReport(Path bundlePath, String summary, boolean success) {}

  static String formatRatio(Double ratio) {
    if (ratio == null) return "n/a";
    return String.format(Locale.ROOT, "%.1f%%", ratio * 100.0d);
  }

  List<RuntimeDiagnosticEvent> recentEvents(int limit);

  void clearEvents();

  boolean removeEvent(RuntimeDiagnosticEvent event);

  boolean isEnabled();

  void setEnabled(boolean enabled);

  boolean isTableLoggingPaused();

  void setTableLoggingPaused(boolean paused);

  StatusSnapshot statusSnapshot();

  void requestImmediateRefresh();

  MemoryDiagnosticsExportReport captureMemoryDiagnosticsBundle(boolean includeHeapDump);

  void addStateListener(PropertyChangeListener listener);

  void removeStateListener(PropertyChangeListener listener);
}

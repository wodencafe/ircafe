package cafe.woden.ircclient.ui.shell;

import cafe.woden.ircclient.diagnostics.api.RuntimeJfrPort;
import cafe.woden.ircclient.ui.localization.UiMessages;
import java.util.Objects;
import java.util.function.Consumer;

/** Describes the Java Flight Recorder's state and snapshots in text for the user. */
final class JfrReports {

  private final UiMessages messages;
  private final RuntimeJfrPort jfr;

  /**
   * @param jfr the flight recorder, or null if unavailable
   */
  JfrReports(UiMessages messages, RuntimeJfrPort jfr) {
    this.messages = Objects.requireNonNull(messages, "messages");
    this.jfr = jfr;
  }

  String status() {
    return jfr != null ? jfr.statusReport() : messages.text("app.menu.memory.jfr.unavailable");
  }

  /** Captures a snapshot in the background, then reports how it went from that thread. */
  void captureSnapshotAsync(Consumer<String> onComplete) {
    Thread.startVirtualThread(() -> onComplete.accept(captureSnapshot()));
  }

  private String captureSnapshot() {
    try {
      if (jfr != null) {
        RuntimeJfrPort.SnapshotReport snapshot = jfr.captureSnapshot();
        return snapshot != null
            ? snapshot.summary()
            : messages.text("app.menu.memory.jfr.snapshot.noData");
      }
      return messages.text("app.menu.memory.jfr.unavailable");
    } catch (Throwable t) {
      return messages.text(
          "app.menu.memory.jfr.snapshot.failed", Objects.toString(t.getMessage(), ""));
    }
  }
}

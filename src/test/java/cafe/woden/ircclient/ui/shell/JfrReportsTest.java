package cafe.woden.ircclient.ui.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.diagnostics.api.RuntimeJfrPort;
import cafe.woden.ircclient.ui.localization.UiMessages;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class JfrReportsTest {

  private final RuntimeJfrPort jfr = mock(RuntimeJfrPort.class);

  @Test
  void capturesOffTheEventDispatchThread() throws Exception {
    AtomicBoolean ranOnEdt = new AtomicBoolean(true);
    when(jfr.captureSnapshot())
        .thenAnswer(
            __ -> {
              ranOnEdt.set(SwingUtilities.isEventDispatchThread());
              return new RuntimeJfrPort.SnapshotReport(null, "snapshot ok");
            });
    CompletableFuture<String> report = new CompletableFuture<>();
    JfrReports reports = new JfrReports(UiMessages.bundledDefaults(), jfr);

    SwingUtilities.invokeAndWait(() -> reports.captureSnapshotAsync(report::complete));

    assertEquals("snapshot ok", report.get(5, TimeUnit.SECONDS));
    assertFalse(ranOnEdt.get());
  }

  @Test
  void reportsAFailedCapture() throws Exception {
    when(jfr.captureSnapshot()).thenThrow(new IllegalStateException("disk full"));

    assertTrue(capture(jfr).contains("disk full"));
  }

  @Test
  void reportsACaptureWithoutData() throws Exception {
    assertEquals("No snapshot data.", capture(jfr));
  }

  @Test
  void saysWhenTheRecorderIsUnavailable() throws Exception {
    assertEquals("JFR service is unavailable.", capture(null));
    assertEquals(
        "JFR service is unavailable.", new JfrReports(UiMessages.bundledDefaults(), null).status());
  }

  private static String capture(RuntimeJfrPort jfr) throws Exception {
    CompletableFuture<String> report = new CompletableFuture<>();
    new JfrReports(UiMessages.bundledDefaults(), jfr).captureSnapshotAsync(report::complete);
    return report.get(5, TimeUnit.SECONDS);
  }
}

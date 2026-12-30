package cafe.woden.ircclient.ui.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class SwingEdtExecutorTest {

  private final SwingEdtExecutor edt = new SwingEdtExecutor();
  private final Logger logger = (Logger) LoggerFactory.getLogger(SwingEdtExecutor.class);
  private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

  @BeforeEach
  void captureLogs() {
    logs.start();
    logger.addAppender(logs);
  }

  @AfterEach
  void stopCapturingLogs() {
    logger.detachAppender(logs);
  }

  @Test
  void returnsTheResultFromTheSwingThreadWithoutLogging() {
    assertEquals(true, edt.call(SwingUtilities::isEventDispatchThread, false));
    assertTrue(logs.list.isEmpty());
  }

  @Test
  void logsAFailureFromAnotherThreadAndReturnsTheFallback() {
    assertEquals("fallback", edt.call(failing(new IllegalStateException("no window")), "fallback"));
    assertLoggedOnce("no window");
  }

  @Test
  void logsAFailureOnTheSwingThreadAndReturnsTheFallback() throws Exception {
    AtomicReference<String> result = new AtomicReference<>();
    SwingUtilities.invokeAndWait(
        () -> result.set(edt.call(failing(new IllegalStateException("no window")), "fallback")));
    assertEquals("fallback", result.get());
    assertLoggedOnce("no window");
  }

  @Test
  void logsAnErrorThrownWhileAnotherThreadWaits() {
    Supplier<String> supplier =
        () -> {
          throw new AssertionError("broken");
        };
    assertEquals("fallback", edt.call(supplier, "fallback"));
    assertLoggedOnce("broken");
  }

  private static Supplier<String> failing(RuntimeException failure) {
    return () -> {
      throw failure;
    };
  }

  private void assertLoggedOnce(String causeMessage) {
    assertEquals(1, logs.list.size());
    ILoggingEvent event = logs.list.getFirst();
    assertEquals(Level.WARN, event.getLevel());
    assertEquals(causeMessage, event.getThrowableProxy().getMessage());
  }
}

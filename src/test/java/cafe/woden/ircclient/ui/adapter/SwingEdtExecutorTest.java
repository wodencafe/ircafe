package cafe.woden.ircclient.ui.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class SwingEdtExecutorTest {
  private final Logger logger = (Logger) LoggerFactory.getLogger(SwingEdtExecutor.class);
  private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
  private final SwingEdtExecutor executor = new SwingEdtExecutor();

  @BeforeEach
  void captureLogs() {
    logs.start();
    logger.addAppender(logs);
  }

  @AfterEach
  void stopCapturingLogs() {
    logger.detachAppender(logs);
    logs.stop();
  }

  @Test
  void failureOffEdtIsLoggedAndReturnsFallback() {
    assertEquals("fallback", executor.call(SwingEdtExecutorTest::fail, "fallback"));
    assertFailureLogged();
  }

  @Test
  void failureOnEdtIsLoggedAndReturnsFallback() throws Exception {
    AtomicReference<String> result = new AtomicReference<>();
    SwingUtilities.invokeAndWait(
        () -> result.set(executor.call(SwingEdtExecutorTest::fail, "fallback")));
    assertEquals("fallback", result.get());
    assertFailureLogged();
  }

  @Test
  void successReturnsResultWithoutLogging() {
    assertEquals("result", executor.call(() -> "result", "fallback"));
    assertTrue(logs.list.isEmpty());
  }

  private static String fail() {
    throw new IllegalStateException("dialog failed");
  }

  private void assertFailureLogged() {
    assertEquals(1, logs.list.size());
    ILoggingEvent event = logs.list.getFirst();
    assertEquals(Level.WARN, event.getLevel());
    assertEquals("dialog failed", event.getThrowableProxy().getMessage());
  }
}

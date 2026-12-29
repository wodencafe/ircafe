package cafe.woden.ircclient.ui.adapter;

import java.lang.reflect.InvocationTargetException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Small helper to centralize EDT handoff for Swing-facing adapters. */
final class SwingEdtExecutor {
  private static final Logger log = LoggerFactory.getLogger(SwingEdtExecutor.class);

  void run(Runnable task) {
    if (SwingUtilities.isEventDispatchThread()) {
      task.run();
    } else {
      SwingUtilities.invokeLater(task);
    }
  }

  /**
   * Returns the supplier's result from the Swing thread, or the fallback if it fails. Failures are
   * logged because callers cannot tell the fallback from a real answer such as "cancelled".
   */
  <T> T call(Supplier<T> supplier, T fallback) {
    if (supplier == null) return fallback;
    if (SwingUtilities.isEventDispatchThread()) return getOrFallback(supplier, fallback);

    AtomicReference<T> out = new AtomicReference<>(fallback);
    try {
      SwingUtilities.invokeAndWait(() -> out.set(getOrFallback(supplier, fallback)));
    } catch (InterruptedException e) {
      log.debug("Interrupted while waiting for a UI call; using the fallback result", e);
      return fallback;
    } catch (InvocationTargetException e) {
      logFailure(e.getCause());
      return fallback;
    }
    return out.get();
  }

  private static <T> T getOrFallback(Supplier<T> supplier, T fallback) {
    try {
      return supplier.get();
    } catch (Exception e) {
      logFailure(e);
      return fallback;
    }
  }

  private static void logFailure(Throwable failure) {
    log.warn("UI call failed; using the fallback result", failure);
  }
}

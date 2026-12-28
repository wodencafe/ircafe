package cafe.woden.ircclient.ui.adapter;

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

  <T> T call(Supplier<T> supplier, T fallback) {
    if (supplier == null) return fallback;
    if (SwingUtilities.isEventDispatchThread()) {
      try {
        return supplier.get();
      } catch (Exception e) {
        log.warn("UI call failed; using fallback result", e);
        return fallback;
      }
    }

    AtomicReference<T> out = new AtomicReference<>(fallback);
    try {
      SwingUtilities.invokeAndWait(
          () -> {
            try {
              out.set(supplier.get());
            } catch (Exception e) {
              log.warn("UI call failed; using fallback result", e);
              out.set(fallback);
            }
          });
    } catch (Exception e) {
      log.warn("UI call failed; using fallback result", e);
      return fallback;
    }
    return out.get();
  }
}

package cafe.woden.ircclient.logging.internal;

import cafe.woden.ircclient.config.properties.ConfigPropertyKeys;
import cafe.woden.ircclient.config.properties.LogProperties;
import cafe.woden.ircclient.util.VirtualThreads;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionTemplate;

public class ChatLogService implements ChatLogWriter, AutoCloseable {

  private static final Logger log = LoggerFactory.getLogger(ChatLogService.class);

  // Conservative bounds for configurable values.
  private static final int DEFAULT_MAX_QUEUE = 50_000;
  private static final int DEFAULT_BATCH_SIZE = 250;
  private static final int MIN_MAX_QUEUE = 100;
  private static final int MAX_MAX_QUEUE = 1_000_000;
  private static final int MIN_BATCH_SIZE = 1;
  private static final int MAX_BATCH_SIZE = 10_000;
  private static final long WRITER_POLL_TIMEOUT_MS = 250;
  private static final long WRITER_STOP_TIMEOUT_MS = TimeUnit.SECONDS.toMillis(15);

  private final int maxQueue;
  private final int batchSize;
  private final BlockingQueue<LogLine> queue;
  private final Thread writerThread;
  private final ChatLogRepository repo;
  private final TransactionTemplate tx;
  private final LogProperties props;

  private final AtomicBoolean closed = new AtomicBoolean(false);
  private final AtomicLong dropped = new AtomicLong(0);

  private final Object flushLock = new Object();

  public ChatLogService(ChatLogRepository repo, TransactionTemplate tx, LogProperties props) {
    this.repo = Objects.requireNonNull(repo, "repo");
    this.tx = Objects.requireNonNull(tx, "tx");
    this.props = Objects.requireNonNull(props, "props");
    this.maxQueue =
        clamp(
            props.writerQueueMax(),
            DEFAULT_MAX_QUEUE,
            MIN_MAX_QUEUE,
            MAX_MAX_QUEUE,
            ConfigPropertyKeys.LOGGING_WRITER_QUEUE_MAX);
    this.batchSize =
        clamp(
            props.writerBatchSize(),
            DEFAULT_BATCH_SIZE,
            MIN_BATCH_SIZE,
            MAX_BATCH_SIZE,
            ConfigPropertyKeys.LOGGING_WRITER_BATCH_SIZE);
    this.queue = new LinkedBlockingQueue<>(maxQueue);

    this.writerThread = VirtualThreads.unstarted("ircafe-chatlog-writer", this::writerLoop);
    this.writerThread.start();
  }

  @Override
  public void log(LogLine line) {
    if (line == null) return;
    if (closed.get()) return;

    // Respect master toggle defensively (even though this service is only wired when enabled).
    if (!Boolean.TRUE.equals(props.enabled())) return;

    if (!queue.offer(line)) {
      long d = dropped.incrementAndGet();
      // Don't spam logs; warn occasionally.
      if (d == 1 || d % 1000 == 0) {
        log.warn(
            "[ircafe] Chat log queue full ({} max). Dropping lines. Dropped so far: {}",
            maxQueue,
            d);
      }
    }
  }

  private void writerLoop() {
    while (true) {
      try {
        LogLine first = queue.poll(WRITER_POLL_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        if (first != null) {
          flushSafely(first);
        }
      } catch (InterruptedException ie) {
        // Re-check shutdown condition below.
      }

      if (closed.get() && queue.isEmpty()) {
        return;
      }
    }
  }

  private void flushSafely(LogLine first) {
    try {
      synchronized (flushLock) {
        flushOnceLocked(first);
      }
    } catch (Throwable t) {
      log.warn("[ircafe] Chat log flush failed", t);
    }
  }

  /**
   * Flush queued log lines immediately (best effort).
   *
   * <p>Safe to call from any thread.
   */
  public void flushNow() {
    synchronized (flushLock) {
      flushOnceLocked(null);
    }
  }

  private void flushOnceLocked(LogLine first) {
    List<LogLine> batch = new ArrayList<>(batchSize);
    if (first != null) {
      batch.add(first);
    }

    while (true) {
      if (batch.size() < batchSize) {
        queue.drainTo(batch, batchSize - batch.size());
      }
      if (batch.isEmpty()) {
        return;
      }

      List<LogLine> toWrite = batch;
      tx.executeWithoutResult(status -> repo.insertBatch(toWrite));

      if (queue.isEmpty()) {
        return;
      }
      batch = new ArrayList<>(batchSize);
    }
  }

  /** Flush anything remaining and stop the background thread. */
  @Override
  public void close() {
    if (!closed.compareAndSet(false, true)) return;

    writerThread.interrupt();
    if (!awaitWriterStop()) {
      log.warn(
          "[ircafe] Chat log writer did not stop within {} ms (queued lines: {})",
          WRITER_STOP_TIMEOUT_MS,
          queue.size());
    }
  }

  private boolean awaitWriterStop() {
    long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(WRITER_STOP_TIMEOUT_MS);
    while (writerThread.isAlive()) {
      long remainingNanos = deadlineNanos - System.nanoTime();
      if (remainingNanos <= 0) {
        return false;
      }
      long waitMillis =
          Math.min(
              WRITER_POLL_TIMEOUT_MS, Math.max(1, TimeUnit.NANOSECONDS.toMillis(remainingNanos)));
      try {
        writerThread.join(waitMillis);
      } catch (InterruptedException ie) {
        Thread.currentThread().interrupt();
        return false;
      }
    }
    return true;
  }

  private static int clamp(Integer raw, int fallback, int min, int max, String settingName) {
    int v = raw == null ? fallback : raw;
    if (v < min) {
      log.warn("[ircafe] {}={} is below minimum {}; using {}", settingName, v, min, fallback);
      return fallback;
    }
    if (v > max) {
      log.warn("[ircafe] {}={} is above maximum {}; using {}", settingName, v, max, fallback);
      return fallback;
    }
    return v;
  }
}

package cafe.woden.ircclient.ui.chat.transcript.history;

import cafe.woden.ircclient.logging.history.ChatHistoryService;
import cafe.woden.ircclient.logging.history.ChatHistoryTranscriptPort;
import cafe.woden.ircclient.logging.history.HistoryLine;
import cafe.woden.ircclient.logging.history.LoadOlderControlState;
import cafe.woden.ircclient.model.TargetRef;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.CompletableEmitter;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.swing.SwingUtilities;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.jmolecules.architecture.layered.InterfaceLayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * Prepends the first slice of persisted history into a transcript when its target is opened.
 *
 * <p>A small slice goes in as one pass; a larger one is spread over time-budgeted chunks so the EDT
 * stays responsive. When older history exists beyond the slice, the paging control is put in place
 * first so the slice lands below it. A dated divider separates the history from what the session
 * has already shown.
 */
@Component
@InterfaceLayer
@Lazy
@RequiredArgsConstructor
public class InitialHistoryPrefiller {

  private static final Logger log = LoggerFactory.getLogger(InitialHistoryPrefiller.class);

  private static final int MIN_LINES_PER_CHUNK = 2;
  private static final int FAST_PATH_MAX_LINES = 100;

  private static final DateTimeFormatter DIVIDER_DATE_FMT =
      DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM);

  @NonNull private final ChatHistoryTranscriptPort transcripts;
  @NonNull private final OlderHistoryPager olderHistoryPager;

  /**
   * Renders {@code linesOldestFirst} at the top of the target's transcript.
   *
   * <p>Nothing happens until the returned {@link Completable} is subscribed. All rendering runs on
   * the EDT; completion is signalled there too, once the lines and their divider are in place, and
   * a rendering failure is signalled as an error.
   *
   * @param history the service the paging control should ask for older pages
   * @param hasMore whether older history exists beyond these lines
   * @param fallbackPageSize page size for the paging control when the configured one is unreadable
   */
  Completable prefill(
      ChatHistoryService history,
      TargetRef target,
      List<HistoryLine> linesOldestFirst,
      boolean hasMore,
      int fallbackPageSize) {
    return Completable.create(
        emitter ->
            SwingUtilities.invokeLater(
                () ->
                    start(history, target, linesOldestFirst, hasMore, fallbackPageSize, emitter)));
  }

  private void start(
      ChatHistoryService history,
      TargetRef target,
      List<HistoryLine> lines,
      boolean hasMore,
      int fallbackPageSize,
      CompletableEmitter emitter) {
    try {
      // If older rows exist beyond this batch, render the in-transcript paging control first,
      // so history gets inserted *below* it.
      if (hasMore) {
        try {
          transcripts.ensureLoadOlderMessagesControl(target);
          transcripts.setLoadOlderMessagesControlState(target, LoadOlderControlState.READY);
          olderHistoryPager.installHandler(history, target, fallbackPageSize, null);
        } catch (Exception ignored) {
        }
      }

      int insertAt = hasMore ? transcripts.loadOlderInsertOffset(target) : 0;
      long startedNs = System.nanoTime();
      if (lines.size() <= FAST_PATH_MAX_LINES) {
        log.debug(
            "[history] initial-prefill start target={} mode=small-batch lines={} hasMore={} "
                + "forceDeferRichText=true maxFastPathLines={}",
            target,
            lines.size(),
            hasMore,
            FAST_PATH_MAX_LINES);
        Prefill prefill = new Prefill(target, lines, hasMore, 0, 0, 0, startedNs, emitter);
        transcripts.beginHistoryInsertBatch(target, true);
        try {
          int pos = insertAt;
          int inserted = 0;
          long newestHistoryTs = 0L;
          for (HistoryLine line : lines) {
            pos = HistoryLineInserter.insertAt(transcripts, target, pos, line);
            inserted++;
            newestHistoryTs = line.tsEpochMs();
          }
          finish(prefill, pos, inserted, newestHistoryTs, "small-batch", 1);
        } finally {
          try {
            transcripts.endHistoryInsertBatch(target);
          } catch (Exception ignored) {
          }
        }
        return;
      }

      int chunkSize = HistoryReplaySettings.loadOlderChunkSize(transcripts);
      int chunkDelayMs = HistoryReplaySettings.loadOlderChunkDelayMs(transcripts);
      int chunkEdtBudgetMs = HistoryReplaySettings.loadOlderChunkEdtBudgetMs(transcripts);
      log.debug(
          "[history] initial-prefill start target={} mode=chunked lines={} hasMore={} "
              + "chunkSize={} chunkDelayMs={} chunkBudgetMs={} forceDeferRichText=true",
          target,
          lines.size(),
          hasMore,
          chunkSize,
          chunkDelayMs,
          chunkEdtBudgetMs);
      transcripts.beginHistoryInsertBatch(target, true);
      prependInChunks(
          new Prefill(
              target,
              lines,
              hasMore,
              chunkSize,
              chunkDelayMs,
              chunkEdtBudgetMs,
              startedNs,
              emitter),
          0,
          insertAt,
          0,
          0L,
          1,
          0L,
          -1);
    } catch (Exception e) {
      emitter.tryOnError(e);
    }
  }

  /** Everything about one prefill that stays fixed while its chunks are prepended. */
  private record Prefill(
      TargetRef target,
      List<HistoryLine> lines,
      boolean hasMore,
      int chunkSize,
      int chunkDelayMs,
      int chunkEdtBudgetMs,
      long startedNs,
      CompletableEmitter emitter) {}

  private void prependInChunks(
      Prefill prefill,
      int nextIndexInclusive,
      int insertAt,
      int insertedSoFar,
      long newestHistoryTs,
      int chunkNumber,
      long prevChunkEndNs,
      int prevPlannedDelayMs) {
    if (!SwingUtilities.isEventDispatchThread()) {
      SwingUtilities.invokeLater(
          () ->
              prependInChunks(
                  prefill,
                  nextIndexInclusive,
                  insertAt,
                  insertedSoFar,
                  newestHistoryTs,
                  chunkNumber,
                  prevChunkEndNs,
                  prevPlannedDelayMs));
      return;
    }

    final TargetRef target = prefill.target();
    final List<HistoryLine> lines = prefill.lines();
    boolean finished = false;
    try {
      int maxLines = Math.max(1, prefill.chunkSize());
      long budgetNs = HistoryChunking.chunkBudgetNs(prefill.chunkEdtBudgetMs());
      int minLinesBeforeBudget =
          HistoryChunking.minLinesBeforeBudget(maxLines, MIN_LINES_PER_CHUNK);
      long chunkStartNs = System.nanoTime();
      long sincePrevChunkMs = -1L;
      if (prevChunkEndNs > 0L && chunkStartNs >= prevChunkEndNs) {
        sincePrevChunkMs = TimeUnit.NANOSECONDS.toMillis(chunkStartNs - prevChunkEndNs);
      }
      long delayOvershootMs = -1L;
      if (sincePrevChunkMs >= 0L && prevPlannedDelayMs >= 0) {
        delayOvershootMs = Math.max(0L, sincePrevChunkMs - prevPlannedDelayMs);
      }
      long deadlineNs = chunkStartNs + budgetNs;
      int nextIndex = Math.max(0, nextIndexInclusive);
      int safeInsertAt = Math.max(0, insertAt);
      int inserted = Math.max(0, insertedSoFar);
      long newestTs = newestHistoryTs;
      int insertedThisChunk = 0;

      while (nextIndex < lines.size() && insertedThisChunk < maxLines) {
        HistoryLine line = lines.get(nextIndex);
        safeInsertAt = HistoryLineInserter.insertAt(transcripts, target, safeInsertAt, line);
        nextIndex++;
        inserted++;
        insertedThisChunk++;
        newestTs = line != null ? line.tsEpochMs() : newestTs;
        if (insertedThisChunk >= minLinesBeforeBudget && System.nanoTime() >= deadlineNs) break;
      }

      long chunkEndNs = System.nanoTime();
      long elapsedNs = Math.max(0L, chunkEndNs - chunkStartNs);
      int nextDelayMs =
          HistoryChunking.effectiveInterChunkDelayMs(prefill.chunkDelayMs(), elapsedNs);
      int remaining = Math.max(0, lines.size() - nextIndex);
      long chunkElapsedMs = Math.max(0L, TimeUnit.NANOSECONDS.toMillis(Math.max(0L, elapsedNs)));
      if (log.isTraceEnabled()) {
        log.trace(
            "[history] initial-prefill chunk target={} chunk={} insertedThisChunk={} insertedTotal={} "
                + "remaining={} chunkElapsedMs={} sincePrevChunkMs={} prevPlannedDelayMs={} "
                + "delayOvershootMs={} nextDelayMs={} budgetMs={} maxLines={}",
            target,
            chunkNumber,
            insertedThisChunk,
            inserted,
            remaining,
            chunkElapsedMs,
            sincePrevChunkMs,
            prevPlannedDelayMs,
            delayOvershootMs,
            nextDelayMs,
            Math.max(1, Math.min(33, prefill.chunkEdtBudgetMs())),
            maxLines);
      }

      if (nextIndex < lines.size()) {
        final int nextIndexFinal = nextIndex;
        final int nextInsertAt = safeInsertAt;
        final int nextInserted = inserted;
        final long nextNewestTs = newestTs;
        HistoryChunking.scheduleNextChunk(
            nextDelayMs,
            () ->
                prependInChunks(
                    prefill,
                    nextIndexFinal,
                    nextInsertAt,
                    nextInserted,
                    nextNewestTs,
                    chunkNumber + 1,
                    chunkEndNs,
                    nextDelayMs));
        return;
      }

      finished = true;
      finish(prefill, safeInsertAt, inserted, newestTs, "chunked", chunkNumber);
    } catch (Exception e) {
      finished = true;
      prefill.emitter().tryOnError(e);
    } finally {
      if (!finished) return;
      try {
        transcripts.endHistoryInsertBatch(target);
      } catch (Exception ignored) {
      }
    }
  }

  /** Places the divider under the inserted history and signals completion. */
  private void finish(
      Prefill prefill, int pos, int inserted, long newestHistoryTs, String mode, int chunks) {
    final TargetRef target = prefill.target();
    if (inserted > 0) {
      try {
        String label = dividerLabel(newestHistoryTs);
        boolean hasAfter = transcripts.hasContentAfterOffset(target, pos);
        log.debug(
            "[history] {} insertedHistoryLines={} posAfter={} hasAfter={} divider={}",
            target,
            inserted,
            pos,
            hasAfter,
            hasAfter ? "insert" : "pending");
        if (hasAfter) {
          transcripts.ensureHistoryDivider(target, pos, label);
        } else {
          // If there's nothing below the history we just inserted (e.g., transcript rebuild),
          // defer the divider until the next live append.
          transcripts.markHistoryDividerPending(target, label);
        }
      } catch (Exception ignored) {
      }
    }

    prefill.emitter().onComplete();

    long elapsedMs =
        Math.max(
            0L,
            TimeUnit.NANOSECONDS.toMillis(Math.max(0L, System.nanoTime() - prefill.startedNs())));
    log.debug(
        "[history] initial-prefill done target={} mode={} lines={} chunks={} elapsedMs={} hasMore={}",
        target,
        mode,
        inserted,
        Math.max(1, chunks),
        elapsedMs,
        prefill.hasMore());
  }

  private static String dividerLabel(long tsEpochMs) {
    String date;
    try {
      date =
          DIVIDER_DATE_FMT.format(
              Instant.ofEpochMilli(tsEpochMs).atZone(ZoneId.systemDefault()).toLocalDate());
    } catch (Exception ignored) {
      date = "unknown";
    }
    // Keep it simple: a single-line divider. (Component will be inserted as an embedded Swing
    // widget.)
    return "────────  History — " + date + "  ────────";
  }
}

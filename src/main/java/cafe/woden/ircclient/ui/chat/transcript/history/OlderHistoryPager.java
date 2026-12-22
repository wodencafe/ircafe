package cafe.woden.ircclient.ui.chat.transcript.history;

import cafe.woden.ircclient.logging.history.ChatHistoryService;
import cafe.woden.ircclient.logging.history.ChatHistoryTranscriptPort;
import cafe.woden.ircclient.logging.history.HistoryLine;
import cafe.woden.ircclient.logging.history.LoadOlderControlState;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.SwingEdt;
import java.awt.Component;
import java.util.List;
import java.util.function.BooleanSupplier;
import javax.swing.SwingUtilities;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.jmolecules.architecture.layered.InterfaceLayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;

/**
 * Drives the in-transcript "Load older messages…" control.
 *
 * <p>A click asks the history service for one page off the EDT, then prepends it on the EDT in
 * small time-budgeted chunks while keeping the reader's scroll position. Where the page comes from
 * is the history service's business; this class only knows the transcript.
 */
@org.springframework.stereotype.Component
@InterfaceLayer
@Lazy
@RequiredArgsConstructor
public class OlderHistoryPager {

  private static final Logger log = LoggerFactory.getLogger(OlderHistoryPager.class);

  private static final int MIN_LINES_PER_CHUNK = 2;

  @NonNull private final ChatHistoryTranscriptPort transcripts;

  /**
   * Makes a target's paging control page through {@code history}. Runs on the EDT.
   *
   * @param fallbackPageSize page size to request when the configured one cannot be read
   * @param dividerLabel divider to leave below a prepended page, or {@code null} for none
   */
  void installHandler(
      ChatHistoryService history, TargetRef target, int fallbackPageSize, String dividerLabel) {
    Component control = transcripts.ensureLoadOlderMessagesControl(target);
    transcripts.setLoadOlderMessagesControlHandler(
        target, handler(history, target, control, fallbackPageSize, dividerLabel));
  }

  /**
   * Builds the handler to install on a target's paging control. The handler runs on the EDT and
   * returns whether it accepted the click.
   *
   * @param control the embedded control, used to anchor the scroll position during the prepend
   * @param fallbackPageSize page size to request when the configured one cannot be read
   * @param dividerLabel divider to leave below a prepended page, or {@code null} for none
   */
  BooleanSupplier handler(
      ChatHistoryService history,
      TargetRef target,
      Component control,
      int fallbackPageSize,
      String dividerLabel) {
    return () -> {
      // Decline if paging isn't currently possible.
      if (!history.canLoadOlder(target)) return false;

      // Flip to LOADING immediately.
      transcripts.setLoadOlderMessagesControlState(target, LoadOlderControlState.LOADING);

      // When locked: keep a fixed anchor for the whole load.
      // When unlocked: adapt each chunk to the user's current scroll position.
      final boolean lockViewport = HistoryReplaySettings.lockViewportDuringLoadOlder(transcripts);
      final HistoryScrollAnchor fixedAnchor =
          lockViewport ? HistoryScrollAnchor.capture(control) : null;
      final int limit = Math.max(1, HistoryReplaySettings.pageSize(transcripts, fallbackPageSize));

      var unused =
          history
              .loadOlder(target, limit)
              .observeOn(SwingEdt.scheduler())
              .subscribe(
                  loaded -> {
                    try {
                      // Explicit batch boundary so filtered placeholders/hints don't "bridge"
                      // across separate paging operations.
                      transcripts.beginHistoryInsertBatch(target);

                      List<HistoryLine> lines = loaded.linesOldestFirst();
                      int insertAt = transcripts.loadOlderInsertOffset(target);
                      OlderPage page =
                          new OlderPage(
                              target,
                              lines,
                              loaded.hasMore(),
                              control,
                              fixedAnchor,
                              lockViewport,
                              HistoryReplaySettings.loadOlderChunkSize(transcripts),
                              HistoryReplaySettings.loadOlderChunkDelayMs(transcripts),
                              HistoryReplaySettings.loadOlderChunkEdtBudgetMs(transcripts),
                              dividerLabel);
                      prependInChunks(page, lines.size() - 1, insertAt, 0, insertAt);
                    } catch (Exception e) {
                      failOpen(target, lockViewport, fixedAnchor);
                    }
                  },
                  err -> {
                    log.warn("Older-history load could not start for {}", target, err);
                    failOpen(target, lockViewport, fixedAnchor);
                  });

      return true;
    };
  }

  /** Everything about one loaded page that stays fixed while its chunks are prepended. */
  private record OlderPage(
      TargetRef target,
      List<HistoryLine> lines,
      boolean hasMore,
      Component anchorControl,
      HistoryScrollAnchor fixedAnchor,
      boolean lockViewport,
      int chunkSize,
      int chunkDelayMs,
      int chunkEdtBudgetMs,
      String dividerLabel) {}

  /** Leaves the paging control retryable after a load that could not be rendered. Runs on EDT. */
  private void failOpen(TargetRef target, boolean lockViewport, HistoryScrollAnchor fixedAnchor) {
    transcripts.setLoadOlderMessagesControlState(target, LoadOlderControlState.READY);
    try {
      transcripts.endHistoryInsertBatch(target);
    } catch (Exception ignored) {
    }
    if (lockViewport && fixedAnchor != null) {
      SwingUtilities.invokeLater(fixedAnchor::restoreAfterFinalInsertIfNeeded);
    }
  }

  private void prependInChunks(
      OlderPage page,
      int nextIndexInclusive,
      int insertAt,
      int insertedSoFar,
      int dividerInsertAt) {
    if (!SwingUtilities.isEventDispatchThread()) {
      SwingUtilities.invokeLater(
          () ->
              prependInChunks(page, nextIndexInclusive, insertAt, insertedSoFar, dividerInsertAt));
      return;
    }

    final TargetRef target = page.target();
    boolean finished = false;
    try {
      int maxLines = Math.max(1, page.chunkSize());
      long budgetNs = HistoryChunking.chunkBudgetNs(page.chunkEdtBudgetMs());
      int minLinesBeforeBudget =
          HistoryChunking.minLinesBeforeBudget(maxLines, MIN_LINES_PER_CHUNK);
      long chunkStartNs = System.nanoTime();
      long deadlineNs = chunkStartNs + budgetNs;
      int safeInsertAt = Math.max(0, insertAt);
      int inserted = insertedSoFar;
      int dividerPos = Math.max(0, dividerInsertAt);
      int nextIndex = nextIndexInclusive;
      int insertedThisChunk = 0;
      // Insert newest-to-oldest at a fixed prepend offset so users see lines nearest the current
      // transcript first, while final transcript order stays chronological.
      while (nextIndex >= 0 && insertedThisChunk < maxLines) {
        int beforeInsertAt = safeInsertAt;
        int nextInsertAt =
            HistoryLineInserter.insertAt(
                transcripts, target, safeInsertAt, page.lines().get(nextIndex));
        dividerPos = Math.max(0, dividerPos + (nextInsertAt - beforeInsertAt));
        if (nextInsertAt < safeInsertAt) {
          // Transcript line-cap trimming can shift the fixed prepend point downward.
          safeInsertAt = nextInsertAt;
        }
        nextIndex--;
        inserted++;
        insertedThisChunk++;
        if (insertedThisChunk >= minLinesBeforeBudget && System.nanoTime() >= deadlineNs) break;
      }
      long elapsedNs = Math.max(0L, System.nanoTime() - chunkStartNs);
      int nextDelayMs = HistoryChunking.effectiveInterChunkDelayMs(page.chunkDelayMs(), elapsedNs);

      HistoryScrollAnchor effectiveAnchor =
          page.lockViewport()
              ? page.fixedAnchor()
              : HistoryScrollAnchor.capture(page.anchorControl());
      if (effectiveAnchor != null) {
        effectiveAnchor.restoreDuringInsertIfNeeded();
      }

      if (nextIndex >= 0) {
        final int nextIndexFinal = nextIndex;
        final int nextInsertAt = safeInsertAt;
        final int nextInserted = inserted;
        final int nextDividerPos = dividerPos;
        HistoryChunking.scheduleNextChunk(
            nextDelayMs,
            () ->
                prependInChunks(page, nextIndexFinal, nextInsertAt, nextInserted, nextDividerPos));
        return;
      }

      finished = true;
      if (page.dividerLabel() != null && inserted > 0) {
        try {
          transcripts.ensureHistoryDivider(target, dividerPos, page.dividerLabel());
        } catch (Exception ignored) {
        }
      }
      transcripts.setLoadOlderMessagesControlState(
          target, page.hasMore() ? LoadOlderControlState.READY : LoadOlderControlState.EXHAUSTED);
    } catch (Exception e) {
      finished = true;
      transcripts.setLoadOlderMessagesControlState(target, LoadOlderControlState.READY);
    } finally {
      if (!finished) return;
      try {
        transcripts.endHistoryInsertBatch(target);
      } catch (Exception ignored) {
      }
      if (page.lockViewport() && page.fixedAnchor() != null) {
        // Run once more after document/layout settles from the final chunk.
        SwingUtilities.invokeLater(page.fixedAnchor()::restoreAfterFinalInsertIfNeeded);
      }
    }
  }
}

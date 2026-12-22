package cafe.woden.ircclient.logging.history;

import cafe.woden.ircclient.logging.LogLine;
import cafe.woden.ircclient.model.TargetRef;
import io.reactivex.rxjava3.core.Completable;
import java.util.List;
import javax.swing.SwingUtilities;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.jmolecules.architecture.layered.InfrastructureLayer;
import org.springframework.stereotype.Component;

/**
 * Replays loaded history into transcripts on behalf of the history services.
 *
 * <p>This is the one place the services reach for anything that renders: it depends only on the
 * transcript port, never on where the history came from.
 */
@Component
@InfrastructureLayer
@RequiredArgsConstructor
public class ChatHistoryTranscriptReplayer implements ChatHistoryReplayPort {

  @NonNull private final ChatHistoryTranscriptPort transcripts;
  @NonNull private final OlderHistoryPager olderHistoryPager;
  @NonNull private final InitialHistoryPrefiller initialHistoryPrefiller;
  @NonNull private final TranscriptContentWatcher contentWatcher;

  @Override
  public Completable prefill(
      ChatHistoryService history,
      TargetRef target,
      List<LogLine> linesOldestFirst,
      boolean hasMore,
      int fallbackPageSize) {
    return initialHistoryPrefiller.prefill(
        history, target, linesOldestFirst, hasMore, fallbackPageSize);
  }

  @Override
  public void installOlderHistoryPaging(
      ChatHistoryService history, TargetRef target, int fallbackPageSize, String dividerLabel) {
    olderHistoryPager.installHandler(history, target, fallbackPageSize, dividerLabel);
  }

  @Override
  public void renderReloaded(
      TargetRef target,
      List<LogLine> linesOldestFirst,
      boolean hasMore,
      String dividerLabel,
      Runnable preparePagingControl) {
    SwingUtilities.invokeLater(
        () -> {
          try {
            if (linesOldestFirst == null || linesOldestFirst.isEmpty()) return;

            // Explicit batch boundary so filtered placeholders/hints don't "bridge" across
            // separate loads.
            transcripts.beginHistoryInsertBatch(target);

            // Now that we have something to show, enable the paging control (if available).
            try {
              preparePagingControl.run();
            } catch (Exception ignored) {
            }

            int insertAt = 0;
            try {
              insertAt = transcripts.loadOlderInsertOffset(target);
            } catch (Exception ignored) {
              insertAt = 0;
            }
            int pos = insertAt;
            int inserted = 0;
            for (LogLine line : linesOldestFirst) {
              pos = HistoryLineInserter.insertAt(transcripts, target, pos, line);
              inserted++;
            }

            if (inserted > 0) {
              try {
                transcripts.ensureHistoryDivider(target, pos, dividerLabel);
              } catch (Exception ignored) {
              }
            }

            try {
              transcripts.setLoadOlderMessagesControlState(
                  target, hasMore ? LoadOlderControlState.READY : LoadOlderControlState.EXHAUSTED);
            } catch (Exception ignored) {
            }
          } finally {
            try {
              transcripts.endHistoryInsertBatch(target);
            } catch (Exception ignored) {
            }
          }
        });
  }

  @Override
  public void whenTranscriptHasContent(TargetRef target, Runnable action) {
    contentWatcher.whenTranscriptHasContent(target, action);
  }

  @Override
  public void cancelWaitForContent(TargetRef target) {
    contentWatcher.cancel(target);
  }

  @Override
  public boolean transcriptHasContent(TargetRef target) {
    return contentWatcher.hasContent(target);
  }
}

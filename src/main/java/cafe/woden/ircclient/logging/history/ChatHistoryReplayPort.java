package cafe.woden.ircclient.logging.history;

import cafe.woden.ircclient.logging.LogLine;
import cafe.woden.ircclient.model.TargetRef;
import io.reactivex.rxjava3.core.Completable;
import java.util.List;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.InfrastructureLayer;

/**
 * What a history service asks of the transcript side: put loaded history on screen and keep the
 * in-transcript paging control working.
 *
 * <p>History services decide <em>what</em> to load and track how far back they have gone; every
 * operation here that touches the transcript does its own hop to the EDT, so callers may be on any
 * thread unless a method says otherwise.
 */
@SecondaryPort
@InfrastructureLayer
public interface ChatHistoryReplayPort {

  /**
   * Prepends the first slice of history for a target that has just been opened, with the paging
   * control above it when {@code hasMore} and a dated divider below it.
   *
   * <p>Nothing happens until the returned {@link Completable} is subscribed. It completes on the
   * EDT once the slice is in place and signals a rendering failure as an error.
   *
   * @param history the service the paging control should ask for older pages
   * @param fallbackPageSize page size for the paging control when the configured one is unreadable
   */
  Completable prefill(
      ChatHistoryService history,
      TargetRef target,
      List<LogLine> linesOldestFirst,
      boolean hasMore,
      int fallbackPageSize);

  /**
   * Makes the target's paging control page through {@code history}. Must be called on the EDT.
   *
   * @param fallbackPageSize page size to request when the configured one cannot be read
   * @param dividerLabel divider to leave below each prepended page, or {@code null} for none
   */
  void installOlderHistoryPaging(
      ChatHistoryService history, TargetRef target, int fallbackPageSize, String dividerLabel);

  /**
   * Prepends a freshly reloaded recent slice in one pass and marks the paging control ready or
   * exhausted. An empty slice changes nothing.
   *
   * @param preparePagingControl run on the EDT just before the lines go in, so the control can be
   *     put in place above them
   * @param dividerLabel divider to leave below the slice
   */
  void renderReloaded(
      TargetRef target,
      List<LogLine> linesOldestFirst,
      boolean hasMore,
      String dividerLabel,
      Runnable preparePagingControl);

  /**
   * Runs {@code action} on the EDT as soon as the target's transcript has content: straight away if
   * it already does, otherwise when its first line arrives. At most one action waits per target;
   * asking again while one is waiting is ignored.
   */
  void whenTranscriptHasContent(TargetRef target, Runnable action);

  /** Drops the action still waiting for the target's transcript to get content, if any. */
  void cancelWaitForContent(TargetRef target);

  /** Whether the target's transcript currently shows anything. */
  boolean transcriptHasContent(TargetRef target);
}

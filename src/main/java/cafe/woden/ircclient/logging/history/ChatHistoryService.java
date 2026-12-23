package cafe.woden.ircclient.logging.history;

import cafe.woden.ircclient.model.TargetRef;
import io.reactivex.rxjava3.core.Single;

public interface ChatHistoryService {

  /**
   * Called when the user selects a chat target.
   *
   * <p>Implementations should return quickly (no blocking on the EDT).
   */
  void onTargetSelected(TargetRef target);

  boolean isEnabled();

  /** Whether older history can be loaded for the given target. */
  boolean canLoadOlder(TargetRef target);

  /**
   * Load one page of older history for the given target.
   *
   * <p>Nothing happens until the returned {@link Single} is subscribed; each subscription is one
   * load. It emits exactly one result and reports a failed or refused load as an empty page (with
   * {@link LoadOlderResult#hasMore()} telling the caller whether a retry is worthwhile) rather than
   * as an error.
   *
   * <p>The result is emitted on whichever thread produced it, so a subscriber that touches Swing
   * must {@code observeOn} the EDT itself.
   */
  Single<LoadOlderResult> loadOlder(TargetRef target, int limit);

  /** Reset any per-target paging state/cursors. */
  void reset(TargetRef target);

  /**
   * Whether "Reload recent history" is available for this target.
   *
   * <p>Default: same as {@link #isEnabled()}.
   */
  default boolean canReloadRecent(TargetRef target) {
    if (target == null) return false;
    if (target.isUiOnly()) return false;
    if (target.isStatus()) return false;
    return isEnabled();
  }

  /**
   * Reload the most recent history slice for this target.
   *
   * <p>Default: {@link #reset(TargetRef)} then {@link #onTargetSelected(TargetRef)}.
   */
  default void reloadRecent(TargetRef target) {
    reset(target);
    onTargetSelected(target);
  }
}

package cafe.woden.ircclient.logging.internal.history;

import cafe.woden.ircclient.logging.history.ChatHistoryService;
import cafe.woden.ircclient.logging.history.LoadOlderResult;
import cafe.woden.ircclient.logging.history.LogCursor;
import cafe.woden.ircclient.model.TargetRef;
import io.reactivex.rxjava3.core.Single;
import java.util.List;

public final class NoOpChatHistoryService implements ChatHistoryService {
  @Override
  public void onTargetSelected(TargetRef target) {
    // no-op
  }

  @Override
  public boolean isEnabled() {
    return false;
  }

  @Override
  public boolean canLoadOlder(TargetRef target) {
    return false;
  }

  @Override
  public Single<LoadOlderResult> loadOlder(TargetRef target, int limit) {
    return Single.just(new LoadOlderResult(List.of(), new LogCursor(0, 0), false));
  }

  @Override
  public void reset(TargetRef target) {
    // no-op
  }
}

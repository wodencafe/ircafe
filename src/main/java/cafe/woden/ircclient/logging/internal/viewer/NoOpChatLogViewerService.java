package cafe.woden.ircclient.logging.internal.viewer;

import cafe.woden.ircclient.logging.viewer.ChatLogViewerQuery;
import cafe.woden.ircclient.logging.viewer.ChatLogViewerResult;
import cafe.woden.ircclient.logging.viewer.ChatLogViewerService;
import java.util.List;

/** No-op fallback used when chat logging is disabled. */
public final class NoOpChatLogViewerService implements ChatLogViewerService {

  @Override
  public boolean enabled() {
    return false;
  }

  @Override
  public ChatLogViewerResult search(ChatLogViewerQuery query) {
    return new ChatLogViewerResult(java.util.List.of(), 0, false, false);
  }

  @Override
  public List<String> listUniqueChannels(String serverId, int limit) {
    return List.of();
  }
}

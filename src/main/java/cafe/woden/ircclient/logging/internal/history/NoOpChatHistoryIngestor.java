package cafe.woden.ircclient.logging.internal.history;

import cafe.woden.ircclient.irc.ChatHistoryEntry;
import io.reactivex.rxjava3.core.Single;
import java.util.List;

final class NoOpChatHistoryIngestor implements ChatHistoryIngestor {
  @Override
  public Single<ChatHistoryIngestResult> ingest(
      String serverId, String targetHint, String batchId, List<ChatHistoryEntry> entries) {
    int total = entries == null ? 0 : entries.size();
    return Single.just(
        new ChatHistoryIngestResult(
            false,
            total,
            0,
            total,
            0L,
            0L,
            "Chat logging is disabled; history batch not persisted."));
  }
}

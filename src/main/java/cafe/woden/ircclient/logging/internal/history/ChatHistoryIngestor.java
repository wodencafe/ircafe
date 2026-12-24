package cafe.woden.ircclient.logging.internal.history;

import cafe.woden.ircclient.irc.ChatHistoryEntry;
import io.reactivex.rxjava3.core.Single;
import java.util.List;

/**
 * Persists collected remote history (IRCv3 CHATHISTORY / bouncer playback) into the local chat log
 * DB.
 *
 * <p>When chat logging is disabled, a no-op implementation is used.
 */
public interface ChatHistoryIngestor {

  /**
   * Persist the given history entries off the calling thread.
   *
   * <p>Nothing is persisted until the returned {@link Single} is subscribed. It emits exactly one
   * result, on a background thread, and reports a failed persist as a result whose message says so
   * rather than as an error.
   *
   * @param serverId server/network id
   * @param targetHint best-effort target name associated with the batch
   * @param batchId raw IRCv3 BATCH id (if known)
   * @param entries collected history entries
   */
  Single<ChatHistoryIngestResult> ingest(
      String serverId, String targetHint, String batchId, List<ChatHistoryEntry> entries);
}

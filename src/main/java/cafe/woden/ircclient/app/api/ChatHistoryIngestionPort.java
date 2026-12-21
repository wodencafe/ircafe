package cafe.woden.ircclient.app.api;

import cafe.woden.ircclient.irc.ChatHistoryEntry;
import io.reactivex.rxjava3.core.Single;
import java.util.List;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** App-owned contract for persisting remote history batches. */
@SecondaryPort
@ApplicationLayer
public interface ChatHistoryIngestionPort {

  /**
   * Persist a remote history batch off the calling thread.
   *
   * <p>Nothing is persisted until the returned {@link Single} is subscribed. It emits exactly one
   * result, on a background thread; a failed persist is a result whose message says so, not an
   * error.
   */
  Single<IngestResult> ingest(
      String serverId, String targetHint, String batchId, List<ChatHistoryEntry> entries);

  record IngestResult(
      boolean enabled,
      String message,
      int total,
      int inserted,
      long earliestInsertedEpochMs,
      long latestInsertedEpochMs) {}
}

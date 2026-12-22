package cafe.woden.ircclient.logging.history;

import cafe.woden.ircclient.model.TargetRef;
import java.util.OptionalLong;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.InfrastructureLayer;

/**
 * What history services need to know about a transcript and its paging control in order to decide
 * what to load. Putting lines on screen is {@link ChatHistoryReplayPort}'s job.
 */
@SecondaryPort
@InfrastructureLayer
public interface ChatHistoryTranscriptPort {

  /** Timestamp of the oldest line the transcript currently shows, if it shows any. */
  OptionalLong earliestTimestampEpochMs(TargetRef ref);

  /** Puts the paging control in the transcript if it is not there yet. */
  void showLoadOlderMessagesControl(TargetRef ref);

  void setLoadOlderMessagesControlState(TargetRef ref, LoadOlderControlState state);

  int chatHistoryInitialLoadLines();

  int chatHistoryRemoteRequestTimeoutSeconds();

  int chatHistoryRemoteZncPlaybackTimeoutSeconds();

  int chatHistoryRemoteZncPlaybackWindowMinutes();
}

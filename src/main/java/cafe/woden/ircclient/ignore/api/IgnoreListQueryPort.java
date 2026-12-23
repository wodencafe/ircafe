package cafe.woden.ircclient.ignore.api;

import io.reactivex.rxjava3.core.Flowable;
import java.util.List;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Read/query operations for ignore list state. */
@ApplicationLayer
@SecondaryPort
public interface IgnoreListQueryPort {

  enum ListKind {
    IGNORE,
    SOFT_IGNORE
  }

  record Change(String serverId, ListKind kind) {}

  /** Emits once for every change to a server's hard or soft ignore list. */
  Flowable<Change> changes();

  /** Whether hard-ignore rules also drop CTCP requests from matching senders. */
  boolean hardIgnoreIncludesCtcp();

  /** Whether soft-ignore rules also apply to CTCP requests from matching senders. */
  boolean softIgnoreIncludesCtcp();

  List<String> listMasks(String serverId);

  List<String> listSoftMasks(String serverId);

  List<String> levelsForHardMask(String serverId, String mask);

  List<String> channelsForHardMask(String serverId, String mask);

  long expiresAtEpochMsForHardMask(String serverId, String mask);

  String patternForHardMask(String serverId, String mask);

  IgnoreTextPatternMode patternModeForHardMask(String serverId, String mask);

  boolean repliesForHardMask(String serverId, String mask);
}

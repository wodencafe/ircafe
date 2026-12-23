package cafe.woden.ircclient.ignore.api;

import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Reports whether a sender is ignored, for callers that only need the answer. */
@ApplicationLayer
@SecondaryPort
public interface IgnoreStatusPort {

  /**
   * @param hard whether sender is hard-ignored
   * @param soft whether sender is soft-ignored
   * @param usedHostmask whether matching was done against a useful hostmask
   * @param hostmaskUsed the useful hostmask used for matching (may be blank when
   *     usedHostmask=false)
   */
  record Status(boolean hard, boolean soft, boolean usedHostmask, String hostmaskUsed) {}

  /** Compute ignore status for a sender. */
  Status status(String serverId, String nick, String hostmask);

  /** The hostmask the status was matched on when it is a useful one, otherwise the nick. */
  String bestSeedForMask(String serverId, String nick, String hostmask);
}

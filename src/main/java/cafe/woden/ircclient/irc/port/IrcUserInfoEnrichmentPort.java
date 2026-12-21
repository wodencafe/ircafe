package cafe.woden.ircclient.irc.port;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Queues and tracks the WHO, WHOIS and USERHOST probes that enrich user lists. */
@SecondaryPort
@ApplicationLayer
public interface IrcUserInfoEnrichmentPort {

  void clearServer(String serverId);

  /**
   * True when WHOX can be used for channel-wide scans on this server.
   *
   * <p>We require:
   *
   * <ul>
   *   <li>User info enrichment enabled
   *   <li>WHOIS fallback enabled (because WHOX is used to learn account status)
   *   <li>Observed WHOX support via RPL_ISUPPORT
   * </ul>
   */
  boolean shouldUseWhoxForChannelScan(String serverId);

  /**
   * Provide a roster snapshot for periodic refresh (if enabled).
   *
   * <p>This does not enqueue probes by itself.
   */
  void setRosterSnapshot(String serverId, Collection<String> nicks);

  /** Enqueue USERHOST probes for these nicks (best-effort). */
  void enqueueUserhost(String serverId, Collection<String> nicks);

  /** Enqueue WHOIS probes for these nicks (only executed if WHOIS fallback is enabled). */
  void enqueueWhois(String serverId, Collection<String> nicks);

  /** Enqueue a channel WHO scan (best-effort, rate limited). */
  void enqueueWhoChannel(String serverId, String channel);

  /** Enqueue a channel WHO scan as high priority (promoted to the front of the queue). */
  void enqueueWhoChannelPrioritized(String serverId, String channel);

  /** Enqueue WHOIS probes as high priority (promoted to the front of the queue). */
  void enqueueWhoisPrioritized(String serverId, List<String> nicks);

  /**
   * Record that we saw a user do something (e.g., speak), so WHOIS fallback can prioritize them.
   */
  void noteUserActivity(String serverId, String nick, Instant at);

  /** Returns the last-seen activity time for a nick (best-effort), or null if unknown. */
  Instant lastActiveAt(String serverId, String nick);
}

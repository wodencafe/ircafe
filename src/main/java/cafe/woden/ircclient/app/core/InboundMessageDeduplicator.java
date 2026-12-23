package cafe.woden.ircclient.app.core;

import cafe.woden.ircclient.irc.ircv3.Ircv3MessageIdPort;
import cafe.woden.ircclient.irc.ircv3.Ircv3MessageMutationPort;
import cafe.woden.ircclient.irc.ircv3.spi.Ircv3InboundTagRequest;
import cafe.woden.ircclient.model.TargetRef;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.jmolecules.architecture.layered.ApplicationLayer;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Recognises inbound messages that were already handled, by their IRCv3 message id.
 *
 * <p>Seen ids are kept in a bounded, expiring cache. Suppressions are counted per target and event
 * type, and published as rate-limited {@link IrcMediator.InboundMessageDedupDiagnostics} events.
 */
@Component
@ApplicationLayer
@RequiredArgsConstructor
public class InboundMessageDeduplicator {

  private static final int MAX_KEYS = 50_000;
  private static final Duration TTL = Duration.ofMinutes(30);
  private static final int COUNTER_MAX_KEYS = 4_096;
  private static final Duration COUNTER_TTL = Duration.ofHours(6);
  private static final long DIAGNOSTICS_MIN_EMIT_MS = 10_000L;

  @NonNull private final Ircv3MessageIdPort messageIds;
  @NonNull private final Ircv3MessageMutationPort messageMutations;
  @NonNull private final ApplicationEventPublisher events;

  private final Cache<MessageKey, Boolean> seen =
      Caffeine.newBuilder().maximumSize(MAX_KEYS).expireAfterAccess(TTL).build();
  private final Cache<CounterKey, Long> suppressedCounts =
      Caffeine.newBuilder().maximumSize(COUNTER_MAX_KEYS).expireAfterAccess(COUNTER_TTL).build();
  private final Cache<CounterKey, Long> lastPublishedAtMs =
      Caffeine.newBuilder().maximumSize(COUNTER_MAX_KEYS).expireAfterWrite(COUNTER_TTL).build();
  private final AtomicLong suppressedTotal = new AtomicLong();

  private record MessageKey(String serverId, String target, String eventType, String msgId) {}

  private record CounterKey(String serverId, String target, String eventType) {}

  /**
   * Records the message as seen and returns whether it had been seen before. Messages without an
   * id, and edits or other mutations of an earlier message, are never duplicates.
   */
  public boolean isDuplicate(
      String sid, TargetRef target, String eventType, String messageId, Map<String, String> tags) {
    if (isMutation(tags)) {
      return false;
    }
    String msgId = effectiveMessageId(messageId, tags);
    if (msgId.isBlank()) {
      return false;
    }

    CounterKey counterKey =
        new CounterKey(
            normalize(sid), normalize(target == null ? "" : target.target()), normalize(eventType));
    MessageKey key =
        new MessageKey(counterKey.serverId(), counterKey.target(), counterKey.eventType(), msgId);
    boolean duplicate = seen.asMap().putIfAbsent(key, Boolean.TRUE) != null;
    if (duplicate) {
      recordSuppression(counterKey, msgId);
    }
    return duplicate;
  }

  /** The id to know a message by: from its tags if they carry one, otherwise the given id. */
  public String effectiveMessageId(String messageId, Map<String, String> tags) {
    return messageIds.resolve(tags, messageId);
  }

  private boolean isMutation(Map<String, String> tags) {
    return messageMutations.hasNonReplyMutationTag(
        new Ircv3InboundTagRequest("PRIVMSG", "", "", List.of(), tags));
  }

  private void recordSuppression(CounterKey key, String messageId) {
    long keyCount = suppressedCounts.asMap().merge(key, 1L, Long::sum);
    long total = suppressedTotal.incrementAndGet();
    if (keyCount > 1 && (keyCount % 25L) != 0L) {
      return;
    }

    long now = System.currentTimeMillis();
    Long last = lastPublishedAtMs.getIfPresent(key);
    if (last != null && (now - last) < DIAGNOSTICS_MIN_EMIT_MS) {
      return;
    }
    lastPublishedAtMs.put(key, now);

    try {
      events.publishEvent(
          new IrcMediator.InboundMessageDedupDiagnostics(
              key.serverId(), key.target(), key.eventType(), keyCount, total, messageId));
    } catch (Exception ignored) {
    }
  }

  private static String normalize(String raw) {
    return Objects.toString(raw, "").trim().toLowerCase(Locale.ROOT);
  }
}

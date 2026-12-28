package cafe.woden.ircclient.irc.pircbotx.support;

import cafe.woden.ircclient.irc.ircv3.Ircv3MessageIdRuntimeSupport;
import cafe.woden.ircclient.irc.ircv3.Ircv3MessageTagsRuntimeSupport;
import cafe.woden.ircclient.irc.ircv3.Ircv3ServerTimeRuntimeSupport;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.pircbotx.User;

/** Shared IRCv3 metadata helpers for inbound PircBotX events. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class PircbotxEventMetadata {
  private static final String TAG_IRCAFE_HOSTMASK = "ircafe/hostmask";

  public static Instant inboundAt(
      Object pircbotxEvent, Ircv3ServerTimeRuntimeSupport serverTimeRuntimeSupport) {
    return serverTimeRuntimeSupport.resolveEventOrNow(pircbotxEvent);
  }

  public static Map<String, String> ircv3TagsFromEvent(
      Object event, Ircv3MessageTagsRuntimeSupport messageTagsRuntimeSupport) {
    return Objects.requireNonNull(messageTagsRuntimeSupport, "messageTagsRuntimeSupport")
        .fromEvent(event);
  }

  public static Map<String, String> withObservedHostmaskTag(Map<String, String> tags, User user) {
    Map<String, String> out = (tags == null) ? new HashMap<>() : tags;
    if (user == null) return out;
    String hostmask = PircbotxUtil.hostmaskFromUser(user);
    if (!PircbotxUtil.isUsefulHostmask(hostmask)) return out;
    out.put(TAG_IRCAFE_HOSTMASK, hostmask.trim());
    return out;
  }

  public static String ircv3MessageId(
      Map<String, String> tags, Ircv3MessageIdRuntimeSupport messageIdRuntimeSupport) {
    return Objects.requireNonNull(messageIdRuntimeSupport, "messageIdRuntimeSupport").resolve(tags);
  }
}

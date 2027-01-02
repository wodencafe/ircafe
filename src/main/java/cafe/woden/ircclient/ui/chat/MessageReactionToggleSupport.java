package cafe.woden.ircclient.ui.chat;

import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.chat.transcript.ChatTranscriptStore;
import cafe.woden.ircclient.ui.coordinator.MessageActionCapabilityPolicy;
import cafe.woden.ircclient.ui.input.MessageInputComposeSupport.ReactionCommandResolver;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

/** Shared reaction toggle policy for transcript chips and quick-reaction pickers. */
public final class MessageReactionToggleSupport {

  private MessageReactionToggleSupport() {}

  /** Finds the command for a reaction picked from the quick menu of the chat that a dock shows. */
  public static ReactionCommandResolver quickReactions(
      Supplier<TargetRef> shownTarget,
      ChatTranscriptStore transcripts,
      MessageActionCapabilityPolicy capabilityPolicy,
      Function<String, String> currentNickLookup) {
    return (ircTarget, messageId, reactionToken) -> {
      TargetRef target = shownTarget.get();
      if (target == null) return "";
      // The dock may have moved to another chat since the picker was opened.
      String expectedTarget = Objects.toString(ircTarget, "").trim();
      if (!expectedTarget.isEmpty() && !Objects.equals(target.target(), expectedTarget)) {
        return "";
      }
      return resolveCommand(
          target,
          messageId,
          reactionToken,
          false,
          transcripts,
          capabilityPolicy,
          currentNickLookup);
    };
  }

  public static String resolveCommand(
      TargetRef target,
      String messageId,
      String reactionToken,
      boolean explicitRemovalRequested,
      ChatTranscriptStore transcripts,
      MessageActionCapabilityPolicy capabilityPolicy,
      Function<String, String> currentNickLookup) {
    if (target == null || target.isUiOnly() || capabilityPolicy == null) return "";

    String serverId = Objects.toString(target.serverId(), "").trim();
    String msgId = normalizeMessageId(messageId);
    String token = Objects.toString(reactionToken, "").trim();
    if (serverId.isEmpty() || msgId.isEmpty() || token.isEmpty()) return "";

    boolean remove =
        explicitRemovalRequested
            || hasOwnReaction(target, msgId, token, transcripts, currentNickLookup);
    if (remove) {
      if (!capabilityPolicy.canUnreact(serverId)) return "";
      return "/unreact " + msgId + " " + token;
    }
    if (!capabilityPolicy.canReact(serverId)) return "";
    return "/react " + msgId + " " + token;
  }

  private static boolean hasOwnReaction(
      TargetRef target,
      String messageId,
      String reactionToken,
      ChatTranscriptStore transcripts,
      Function<String, String> currentNickLookup) {
    if (target == null || transcripts == null || currentNickLookup == null) return false;
    String currentNick;
    try {
      currentNick = Objects.toString(currentNickLookup.apply(target.serverId()), "").trim();
    } catch (Exception ignored) {
      return false;
    }
    if (currentNick.isEmpty()) return false;
    return transcripts.hasReactionFromNick(target, messageId, reactionToken, currentNick);
  }

  private static String normalizeMessageId(String rawMessageId) {
    String messageId = Objects.toString(rawMessageId, "").trim();
    return messageId.isEmpty() ? "" : messageId;
  }
}

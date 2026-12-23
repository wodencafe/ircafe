package cafe.woden.ircclient.irc.ircv3;

import cafe.woden.ircclient.irc.ircv3.spi.Ircv3InboundTagRequest;
import cafe.woden.ircclient.irc.ircv3.spi.Ircv3MessageMutationOperation;
import java.util.Objects;
import java.util.Optional;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Renders outbound message mutations (reply, react, edit, redact) and recognises inbound ones. */
@SecondaryPort
@ApplicationLayer
public interface Ircv3MessageMutationPort {

  record OutboundPlan(
      Ircv3MessageMutationOperation operation,
      String rawLine,
      String target,
      String messageId,
      String payload) {
    public OutboundPlan {
      Objects.requireNonNull(operation, "operation");
      Objects.requireNonNull(rawLine, "rawLine");
      Objects.requireNonNull(target, "target");
      Objects.requireNonNull(messageId, "messageId");
      Objects.requireNonNull(payload, "payload");
    }
  }

  record MessageEditObservation(String messageId) {
    public MessageEditObservation {
      Objects.requireNonNull(messageId, "messageId");
    }
  }

  Optional<OutboundPlan> renderReply(String target, String messageId, String message);

  Optional<OutboundPlan> renderReaction(
      String target, String messageId, String reaction, boolean remove);

  Optional<OutboundPlan> renderEdit(String target, String messageId, String editedText);

  Optional<OutboundPlan> renderRedaction(String target, String messageId, String reason);

  Optional<MessageEditObservation> messageEditFromTags(Ircv3InboundTagRequest request);

  boolean hasNonReplyMutationTag(Ircv3InboundTagRequest request);
}

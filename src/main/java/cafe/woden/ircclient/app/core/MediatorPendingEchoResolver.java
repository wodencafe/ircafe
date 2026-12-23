package cafe.woden.ircclient.app.core;

import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.state.api.PendingEchoMessagePort;
import java.util.Optional;
import java.util.function.BiConsumer;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.jmolecules.architecture.layered.ApplicationLayer;
import org.springframework.stereotype.Component;

/**
 * Matches the server's echo of our own messages to the pending line shown when they were sent.
 *
 * <p>Each method returns whether the event was such an echo and has been dealt with. If the pending
 * line is no longer in the transcript, the echo is appended as a normal outgoing line instead.
 */
@Component
@ApplicationLayer
@RequiredArgsConstructor
public class MediatorPendingEchoResolver {

  @NonNull private final UiPort ui;
  @NonNull private final PendingEchoMessagePort pendingEchoes;
  @NonNull private final MediatorTargetUiSupport targetUiSupport;

  public boolean tryResolveChannelMessage(
      String sid, TargetRef channel, TargetRef active, IrcEvent.ChannelMessage event) {
    if (!targetUiSupport.isFromSelf(sid, event.from())) {
      return false;
    }
    var pending = pendingEchoes.consumeByTargetAndText(channel, event.from(), event.text());
    if (pending.isEmpty()) {
      return false;
    }
    String pendingId = pending.get().pendingId();
    targetUiSupport.postTo(
        channel,
        active,
        true,
        dest -> {
          if (!ui.resolvePendingOutgoingChat(
              dest,
              pendingId,
              event.at(),
              event.from(),
              event.text(),
              event.messageId(),
              event.ircv3Tags())) {
            ui.appendChatAt(
                dest,
                event.at(),
                event.from(),
                event.text(),
                true,
                event.messageId(),
                event.ircv3Tags());
          }
        });
    return true;
  }

  public boolean tryResolveChannelAction(
      String sid, TargetRef channel, TargetRef active, IrcEvent.ChannelAction event) {
    if (!targetUiSupport.isFromSelf(sid, event.from())) {
      return false;
    }
    var pending = pendingEchoes.consumeActionByTargetAndText(channel, event.from(), event.action());
    if (pending.isEmpty()) {
      return false;
    }
    String pendingId = pending.get().pendingId();
    targetUiSupport.postTo(
        channel,
        active,
        true,
        dest -> {
          if (!ui.resolvePendingOutgoingAction(
              dest,
              pendingId,
              event.at(),
              event.from(),
              event.action(),
              event.messageId(),
              event.ircv3Tags())) {
            ui.appendActionAt(
                dest,
                event.at(),
                event.from(),
                event.action(),
                true,
                event.messageId(),
                event.ircv3Tags());
          }
        });
    return true;
  }

  /**
   * @param fallbackPm conversation to use when the pending entry does not name one
   * @param allowAutoOpen whether the echo may open the conversation and mark it unread
   */
  public boolean tryResolvePrivateMessage(
      String sid, TargetRef fallbackPm, IrcEvent.PrivateMessage event, boolean allowAutoOpen) {
    if (!targetUiSupport.isFromSelf(sid, event.from())) {
      return false;
    }
    var pending =
        pendingEchoes
            .consumeByTargetAndText(fallbackPm, event.from(), event.text())
            .or(() -> pendingEchoes.consumePrivateFallback(sid, event.from(), event.text()));
    return resolvePrivate(
        pending,
        fallbackPm,
        allowAutoOpen,
        (dest, pendingId) -> {
          if (!ui.resolvePendingOutgoingChat(
              dest,
              pendingId,
              event.at(),
              event.from(),
              event.text(),
              event.messageId(),
              event.ircv3Tags())) {
            ui.appendChatAt(
                dest,
                event.at(),
                event.from(),
                event.text(),
                true,
                event.messageId(),
                event.ircv3Tags());
          }
        });
  }

  /** The action counterpart of {@link #tryResolvePrivateMessage}. */
  public boolean tryResolvePrivateAction(
      String sid, TargetRef fallbackPm, IrcEvent.PrivateAction event, boolean allowAutoOpen) {
    if (!targetUiSupport.isFromSelf(sid, event.from())) {
      return false;
    }
    var pending =
        pendingEchoes
            .consumeActionByTargetAndText(fallbackPm, event.from(), event.action())
            .or(
                () ->
                    pendingEchoes.consumePrivateActionFallback(sid, event.from(), event.action()));
    return resolvePrivate(
        pending,
        fallbackPm,
        allowAutoOpen,
        (dest, pendingId) -> {
          if (!ui.resolvePendingOutgoingAction(
              dest,
              pendingId,
              event.at(),
              event.from(),
              event.action(),
              event.messageId(),
              event.ircv3Tags())) {
            ui.appendActionAt(
                dest,
                event.at(),
                event.from(),
                event.action(),
                true,
                event.messageId(),
                event.ircv3Tags());
          }
        });
  }

  private boolean resolvePrivate(
      Optional<PendingEchoMessagePort.PendingOutboundChat> pending,
      TargetRef fallbackPm,
      boolean allowAutoOpen,
      BiConsumer<TargetRef, String> render) {
    if (pending.isEmpty()) {
      return false;
    }
    var entry = pending.get();
    TargetRef conversation = entry.target() != null ? entry.target() : fallbackPm;
    if (allowAutoOpen) {
      targetUiSupport.postTo(conversation, true, dest -> render.accept(dest, entry.pendingId()));
    } else {
      render.accept(conversation, entry.pendingId());
    }
    return true;
  }
}

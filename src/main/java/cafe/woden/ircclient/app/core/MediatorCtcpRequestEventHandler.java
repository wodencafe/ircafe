package cafe.woden.ircclient.app.core;

import cafe.woden.ircclient.app.api.InterceptorEventType;
import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.app.api.UiSettingsPort;
import cafe.woden.ircclient.app.outbound.dcc.OutboundDccCommandService;
import cafe.woden.ircclient.ignore.api.InboundIgnorePolicyPort;
import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.model.IrcEventNotificationRule;
import cafe.woden.ircclient.model.TargetRef;
import java.util.Objects;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.jmolecules.architecture.layered.ApplicationLayer;
import org.springframework.stereotype.Component;

/** Shows inbound CTCP requests and hands private DCC offers to the DCC service. */
@Component
@ApplicationLayer
@RequiredArgsConstructor
public class MediatorCtcpRequestEventHandler {

  @NonNull private final UiPort ui;
  @NonNull private final OutboundDccCommandService outboundDccCommandService;
  @NonNull private final UiSettingsPort uiSettingsPort;
  @NonNull private final MediatorTargetUiSupport targetUiSupport;
  @NonNull private final MediatorNotificationSupport notificationSupport;

  void handleCtcpRequest(
      String sid,
      TargetRef status,
      PreparedServerIrcEvent prepared,
      IrcEvent.CtcpRequestReceived event) {
    PreparedCtcpRequest request = prepared.ctcpRequest();
    if (request.decision() == InboundIgnorePolicyPort.Decision.HARD_DROP) {
      return;
    }
    boolean spoiler = request.decision() == InboundIgnorePolicyPort.Decision.SOFT_SPOILER;
    String from = Objects.toString(event.from(), "").trim();
    String channel = Objects.toString(event.channel(), "").trim();

    if ("DCC".equalsIgnoreCase(request.command())
        && channel.isEmpty()
        && outboundDccCommandService.handleInboundDccOffer(
            event.at(), sid, event.from(), request.argument(), spoiler)) {
      return;
    }

    TargetRef dest = resolveDestination(sid, status, from, channel);
    if (channel.isEmpty()) {
      markPeerOnlineWhenShownInTheirConversation(sid, from, dest);
    }
    render(dest, event, request, channel, spoiler);
    recordInterceptorEvent(sid, event, request, channel);
    notifyReceived(sid, from, request, channel);
  }

  private TargetRef resolveDestination(String sid, TargetRef status, String from, String channel) {
    if (uiSettingsPort.get().ctcpRequestsInActiveTargetEnabled()) {
      return targetUiSupport.resolveActiveOrStatus(sid, status);
    }
    if (!channel.isEmpty()) {
      return new TargetRef(sid, channel);
    }
    if (!from.isEmpty()) {
      return new TargetRef(sid, from);
    }
    return status != null ? status : targetUiSupport.safeStatusTarget();
  }

  private void markPeerOnlineWhenShownInTheirConversation(String sid, String from, TargetRef dest) {
    if (dest == null) {
      return;
    }
    String peer = normalizePeer(from);
    if (!peer.isEmpty() && peer.equalsIgnoreCase(normalizePeer(dest.target()))) {
      targetUiSupport.markPrivateMessagePeerOnline(sid, peer);
    }
  }

  private void render(
      TargetRef dest,
      IrcEvent.CtcpRequestReceived event,
      PreparedCtcpRequest request,
      String channel,
      boolean spoiler) {
    String command =
        request.command().isBlank()
            ? Objects.toString(event.command(), "").trim()
            : request.command();
    String rendered =
        "\u2190 "
            + event.from()
            + " CTCP "
            + command
            + (request.argument().isBlank() ? "" : " " + request.argument())
            + (channel.isEmpty() ? "" : " in " + channel);

    targetUiSupport.postTo(
        dest,
        true,
        target -> {
          if (spoiler) {
            ui.appendSpoilerChatAt(target, event.at(), "(ctcp)", rendered);
          } else {
            ui.appendStatusAt(target, event.at(), "(ctcp)", rendered);
          }
        });
  }

  private void recordInterceptorEvent(
      String sid, IrcEvent.CtcpRequestReceived event, PreparedCtcpRequest request, String channel) {
    notificationSupport.recordInterceptorEvent(
        sid,
        channel.isEmpty() ? "status" : channel,
        event.from(),
        notificationSupport.learnedHostmaskForNick(sid, event.from()),
        request.normalizedText().isBlank() ? "CTCP" : request.normalizedText(),
        InterceptorEventType.CTCP,
        "");
  }

  private void notifyReceived(
      String sid, String from, PreparedCtcpRequest request, String channel) {
    String title =
        from.isEmpty()
            ? "CTCP request received"
            : "CTCP from " + from + (channel.isEmpty() ? "" : " in " + channel);
    String body = request.command().isEmpty() ? "CTCP request" : request.command();
    if (!request.argument().isEmpty()) {
      body = body + " " + request.argument();
    }
    notificationSupport.notifyIrcEvent(
        IrcEventNotificationRule.EventType.CTCP_RECEIVED,
        sid,
        channel.isEmpty() ? null : channel,
        from,
        title,
        body,
        request.command(),
        request.argument());
  }

  /** Returns the comparable nick, or an empty string for servers and bouncer pseudo-users. */
  private static String normalizePeer(String raw) {
    String nick =
        Objects.toString(MediatorInboundEventPreparationService.normalizeNickForCompare(raw), "")
            .trim();
    return "server".equalsIgnoreCase(nick) || nick.startsWith("*") ? "" : nick;
  }
}

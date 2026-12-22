package cafe.woden.ircclient.app.core;

import cafe.woden.ircclient.app.api.InterceptorEventType;
import cafe.woden.ircclient.app.api.NotificationRuleMatch;
import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.app.outbound.dcc.OutboundDccCommandService;
import cafe.woden.ircclient.app.translation.MessageTranslationDispatcher;
import cafe.woden.ircclient.ignore.api.InboundIgnorePolicyPort;
import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.irc.ircv3.Ircv3MessageMutationPort;
import cafe.woden.ircclient.irc.ircv3.spi.Ircv3InboundTagRequest;
import cafe.woden.ircclient.irc.port.IrcNegotiatedFeaturePort;
import cafe.woden.ircclient.irc.port.IrcUserInfoEnrichmentPort;
import cafe.woden.ircclient.model.TargetRef;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.jmolecules.architecture.layered.ApplicationLayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Coordinates inbound text/event transcript updates extracted from {@link IrcMediator}. */
@Component
@ApplicationLayer
@RequiredArgsConstructor
public class MediatorInboundTextEventHandler {

  private static final Logger log = LoggerFactory.getLogger(MediatorInboundTextEventHandler.class);

  private final IrcNegotiatedFeaturePort negotiatedFeaturePort;
  private final Ircv3MessageMutationPort messageMutationRuntimeSupport;
  private final InboundMessageDeduplicator messageDeduplicator;
  private final UiPort ui;
  private final TargetCoordinator targetCoordinator;
  private final IrcUserInfoEnrichmentPort userInfoEnrichmentService;
  private final MediatorPendingEchoResolver pendingEchoResolver;
  private final OutboundDccCommandService outboundDccCommandService;
  private final MediatorMemoServObserver memoServObserver;
  private final MediatorNoticeRenderer noticeRenderer;
  private final MessageTranslationDispatcher messageTranslationDispatcher;
  private final MediatorTargetUiSupport mediatorTargetUiSupport;
  private final MediatorInboundTextAlerts inboundTextAlerts;

  public void handleChannelMessage(
      String sid, PreparedServerIrcEvent prepared, IrcEvent.ChannelMessage event) {
    mediatorTargetUiSupport.observeChannelActivity(sid, event.channel());
    TargetRef channel = new TargetRef(sid, event.channel());
    TargetRef active = targetCoordinator.getActiveTarget();
    PreparedChannelText channelText = prepared.channelText();
    NotificationRuleMatch ruleMatch = channelText.ruleMatch();

    userInfoEnrichmentService.noteUserActivity(sid, event.from(), event.at());

    InboundIgnorePolicyPort.Decision decision = channelText.decision();
    if (decision == InboundIgnorePolicyPort.Decision.HARD_DROP) {
      logChannelMessageRoute(sid, event, "ignored");
      return;
    }

    if (pendingEchoResolver.tryResolveChannelMessage(sid, channel, active, event)) {
      logChannelMessageRoute(sid, event, "pending-echo-resolved");
      return;
    }

    if (maybeApplyMessageEditFromTaggedLine(
        sid,
        channel,
        event.at(),
        event.from(),
        event.text(),
        event.messageId(),
        event.ircv3Tags())) {
      logChannelMessageRoute(sid, event, "message-edit-applied");
      return;
    }
    if (messageDeduplicator.isDuplicate(
        sid, channel, "channel-message", event.messageId(), event.ircv3Tags())) {
      logChannelMessageRoute(sid, event, "duplicate-msgid");
      return;
    }

    clearRemoteTypingIndicatorsForSender(channel, event.from());

    if (decision == InboundIgnorePolicyPort.Decision.SOFT_SPOILER) {
      mediatorTargetUiSupport.postTo(
          channel,
          active,
          true,
          dest ->
              ui.appendSpoilerChatAt(
                  dest,
                  event.at(),
                  event.from(),
                  event.text(),
                  event.messageId(),
                  event.ircv3Tags()));
      logChannelMessageRoute(sid, event, "spoiler-ui-submitted");
    } else {
      mediatorTargetUiSupport.postTo(
          channel,
          active,
          true,
          dest -> {
            ui.appendChatAt(
                dest,
                event.at(),
                event.from(),
                event.text(),
                false,
                event.messageId(),
                event.ircv3Tags(),
                ruleMatch != null ? ruleMatch.highlightColor() : null);
            if (!mediatorTargetUiSupport.isFromSelf(sid, event.from())) {
              requestVisibleIncomingMessageTranslation(
                  dest,
                  active,
                  event.at(),
                  event.from(),
                  event.messageId(),
                  event.ircv3Tags(),
                  event.text());
            }
          });
      logChannelMessageRoute(sid, event, "chat-ui-submitted");
    }

    inboundTextAlerts.onChannelText(
        sid,
        event.channel(),
        active,
        event.from(),
        event.text(),
        InterceptorEventType.MESSAGE,
        channelText,
        messageDeduplicator.effectiveMessageId(event.messageId(), event.ircv3Tags()));
  }

  private static void logChannelMessageRoute(
      String sid, IrcEvent.ChannelMessage event, String outcome) {
    if (!log.isDebugEnabled()) return;
    log.debug(
        "[{}] inbound channel message target={} at={} batch={} msgid={} outcome={}",
        sid,
        event.channel(),
        event.at(),
        event.ircv3Tags() == null ? null : event.ircv3Tags().get("batch"),
        event.messageId(),
        outcome);
  }

  public void handleChannelAction(
      String sid, PreparedServerIrcEvent prepared, IrcEvent.ChannelAction event) {
    mediatorTargetUiSupport.observeChannelActivity(sid, event.channel());
    TargetRef channel = new TargetRef(sid, event.channel());
    TargetRef active = targetCoordinator.getActiveTarget();
    PreparedChannelText channelText = prepared.channelText();
    NotificationRuleMatch ruleMatch = channelText.ruleMatch();

    userInfoEnrichmentService.noteUserActivity(sid, event.from(), event.at());

    InboundIgnorePolicyPort.Decision decision = channelText.decision();
    if (decision == InboundIgnorePolicyPort.Decision.HARD_DROP) {
      return;
    }
    if (messageDeduplicator.isDuplicate(
        sid, channel, "channel-action", event.messageId(), event.ircv3Tags())) {
      return;
    }

    clearRemoteTypingIndicatorsForSender(channel, event.from());

    if (pendingEchoResolver.tryResolveChannelAction(sid, channel, active, event)) {
      return;
    }

    if (decision == InboundIgnorePolicyPort.Decision.SOFT_SPOILER) {
      mediatorTargetUiSupport.postTo(
          channel,
          active,
          true,
          dest ->
              ui.appendSpoilerChatAt(
                  dest,
                  event.at(),
                  event.from(),
                  "* " + event.action(),
                  event.messageId(),
                  event.ircv3Tags()));
    } else {
      mediatorTargetUiSupport.postTo(
          channel,
          active,
          true,
          dest ->
              ui.appendActionAt(
                  dest,
                  event.at(),
                  event.from(),
                  event.action(),
                  false,
                  event.messageId(),
                  event.ircv3Tags(),
                  ruleMatch != null ? ruleMatch.highlightColor() : null));
    }

    inboundTextAlerts.onChannelText(
        sid,
        event.channel(),
        active,
        event.from(),
        event.action(),
        InterceptorEventType.ACTION,
        channelText,
        messageDeduplicator.effectiveMessageId(event.messageId(), event.ircv3Tags()));
  }

  public void handlePrivateMessage(
      String sid, PreparedServerIrcEvent prepared, IrcEvent.PrivateMessage event) {
    PreparedPrivateMessage privateMessage = prepared.privateMessage();
    boolean fromSelf = privateMessage.fromSelf();
    String peer = privateMessage.peer();
    TargetRef pm = new TargetRef(sid, peer);
    TargetRef active = targetCoordinator.getActiveTarget();
    boolean allowAutoOpen = targetCoordinator.allowPrivateAutoOpenFromInbound(pm, fromSelf);
    boolean memoServPrivateMessage = !fromSelf && MediatorMemoServObserver.isMemoServ(event.from());
    boolean memoServSelfEcho = fromSelf && MediatorMemoServObserver.isMemoServ(peer);
    if (memoServPrivateMessage) {
      memoServObserver.tracePrivateMessage(sid, event, peer, "received");
    }
    if (memoServSelfEcho) {
      memoServObserver.tracePrivateMessage(sid, event, peer, "suppressed-self-echo");
      return;
    }

    if (fromSelf
        && "*playback".equalsIgnoreCase(peer)
        && event.text() != null
        && event.text().toLowerCase(Locale.ROOT).startsWith("play ")) {
      return;
    }

    if (!fromSelf && !memoServPrivateMessage) {
      userInfoEnrichmentService.noteUserActivity(sid, event.from(), event.at());
      mediatorTargetUiSupport.markPrivateMessagePeerOnline(sid, event.from());
    }

    ParsedCtcp ctcp = privateMessage.ctcp();
    if (!fromSelf && ctcp != null && "DCC".equals(ctcp.commandUpper())) {
      InboundIgnorePolicyPort.Decision dccDecision = privateMessage.dccDecision();
      if (dccDecision == InboundIgnorePolicyPort.Decision.HARD_DROP) {
        return;
      }

      boolean dccHandled =
          outboundDccCommandService.handleInboundDccOffer(
              event.at(),
              sid,
              event.from(),
              ctcp.arg(),
              dccDecision == InboundIgnorePolicyPort.Decision.SOFT_SPOILER);
      if (dccHandled) {
        return;
      }
    }

    InboundIgnorePolicyPort.Decision decision = privateMessage.decision();
    if (decision == InboundIgnorePolicyPort.Decision.HARD_DROP) {
      if (memoServPrivateMessage) {
        memoServObserver.tracePrivateMessage(sid, event, peer, "dropped-hard-ignore");
      }
      return;
    }

    if (pendingEchoResolver.tryResolvePrivateMessage(sid, pm, event, allowAutoOpen)) {
      if (memoServPrivateMessage) {
        memoServObserver.tracePrivateMessage(sid, event, peer, "consumed-as-echo");
      }
      return;
    }

    if (maybeApplyMessageEditFromTaggedLine(
        sid, pm, event.at(), event.from(), event.text(), event.messageId(), event.ircv3Tags())) {
      if (memoServPrivateMessage) {
        memoServObserver.tracePrivateMessage(sid, event, peer, "consumed-as-edit");
      }
      return;
    }
    if (messageDeduplicator.isDuplicate(
        sid, pm, "private-message", event.messageId(), event.ircv3Tags())) {
      if (memoServPrivateMessage) {
        memoServObserver.tracePrivateMessage(sid, event, peer, "suppressed-duplicate");
      }
      return;
    }

    if (memoServPrivateMessage) {
      memoServObserver.observePrivateMessage(sid, event, peer);
      return;
    }

    if (!fromSelf) {
      clearRemoteTypingIndicatorsForSender(pm, event.from());
    }

    if (decision == InboundIgnorePolicyPort.Decision.SOFT_SPOILER) {
      if (allowAutoOpen) {
        mediatorTargetUiSupport.postTo(
            pm,
            active,
            true,
            dest ->
                ui.appendSpoilerChatAt(
                    dest,
                    event.at(),
                    event.from(),
                    event.text(),
                    event.messageId(),
                    event.ircv3Tags()));
      } else {
        ui.appendSpoilerChatAt(
            pm, event.at(), event.from(), event.text(), event.messageId(), event.ircv3Tags());
      }
    } else if (allowAutoOpen) {
      mediatorTargetUiSupport.postTo(
          pm,
          active,
          true,
          dest -> {
            ui.appendChatAt(
                dest,
                event.at(),
                event.from(),
                event.text(),
                fromSelf,
                event.messageId(),
                event.ircv3Tags());
            if (!fromSelf) {
              requestVisibleIncomingMessageTranslation(
                  dest,
                  active,
                  event.at(),
                  event.from(),
                  event.messageId(),
                  event.ircv3Tags(),
                  event.text());
            }
          });
    } else {
      ui.appendChatAt(
          pm,
          event.at(),
          event.from(),
          event.text(),
          fromSelf,
          event.messageId(),
          event.ircv3Tags());
      if (!fromSelf) {
        requestVisibleIncomingMessageTranslation(
            pm,
            active,
            event.at(),
            event.from(),
            event.messageId(),
            event.ircv3Tags(),
            event.text());
      }
    }

    inboundTextAlerts.onPrivateText(
        sid,
        peer,
        fromSelf,
        event.from(),
        event.text(),
        InterceptorEventType.PRIVATE_MESSAGE,
        messageDeduplicator.effectiveMessageId(event.messageId(), event.ircv3Tags()));
  }

  public void handlePrivateAction(
      String sid, PreparedServerIrcEvent prepared, IrcEvent.PrivateAction event) {
    PreparedPrivateAction privateAction = prepared.privateAction();
    boolean fromSelf = privateAction.fromSelf();
    String peer = privateAction.peer();
    TargetRef pm = new TargetRef(sid, peer);
    boolean allowAutoOpen = targetCoordinator.allowPrivateAutoOpenFromInbound(pm, fromSelf);

    if (!fromSelf) {
      userInfoEnrichmentService.noteUserActivity(sid, event.from(), event.at());
      mediatorTargetUiSupport.markPrivateMessagePeerOnline(sid, event.from());
    }

    InboundIgnorePolicyPort.Decision decision = privateAction.decision();
    if (decision == InboundIgnorePolicyPort.Decision.HARD_DROP) {
      return;
    }
    if (messageDeduplicator.isDuplicate(
        sid, pm, "private-action", event.messageId(), event.ircv3Tags())) {
      return;
    }

    if (!fromSelf) {
      clearRemoteTypingIndicatorsForSender(pm, event.from());
    }

    if (pendingEchoResolver.tryResolvePrivateAction(sid, pm, event, allowAutoOpen)) {
      return;
    }

    if (decision == InboundIgnorePolicyPort.Decision.SOFT_SPOILER) {
      if (allowAutoOpen) {
        mediatorTargetUiSupport.postTo(
            pm,
            true,
            dest ->
                ui.appendSpoilerChatAt(
                    dest,
                    event.at(),
                    event.from(),
                    "* " + event.action(),
                    event.messageId(),
                    event.ircv3Tags()));
      } else {
        ui.appendSpoilerChatAt(
            pm,
            event.at(),
            event.from(),
            "* " + event.action(),
            event.messageId(),
            event.ircv3Tags());
      }
    } else if (allowAutoOpen) {
      mediatorTargetUiSupport.postTo(
          pm,
          true,
          dest ->
              ui.appendActionAt(
                  dest,
                  event.at(),
                  event.from(),
                  event.action(),
                  fromSelf,
                  event.messageId(),
                  event.ircv3Tags()));
    } else {
      ui.appendActionAt(
          pm,
          event.at(),
          event.from(),
          event.action(),
          fromSelf,
          event.messageId(),
          event.ircv3Tags());
    }

    inboundTextAlerts.onPrivateText(
        sid,
        peer,
        fromSelf,
        event.from(),
        event.action(),
        InterceptorEventType.PRIVATE_ACTION,
        messageDeduplicator.effectiveMessageId(event.messageId(), event.ircv3Tags()));
  }

  public void handleNotice(
      String sid, TargetRef status, PreparedServerIrcEvent prepared, IrcEvent.Notice event) {
    PreparedNotice notice = prepared.notice();
    boolean fromSelf = notice.fromSelf();
    mediatorTargetUiSupport.markPrivateMessagePeerOnline(sid, event.from());
    InboundIgnorePolicyPort.Decision decision = notice.decision();
    boolean spoiler = decision == InboundIgnorePolicyPort.Decision.SOFT_SPOILER;
    boolean suppress = decision == InboundIgnorePolicyPort.Decision.HARD_DROP;
    TargetRef dest = resolveNoticeDestination(sid, status, event);
    memoServObserver.traceNotice(sid, event, fromSelf, suppress, dest, "received");

    if (maybeApplyMessageEditFromTaggedLine(
        sid, dest, event.at(), event.from(), event.text(), event.messageId(), event.ircv3Tags())) {
      memoServObserver.traceNotice(sid, event, fromSelf, suppress, dest, "consumed-as-edit");
      return;
    }
    if (messageDeduplicator.isDuplicate(
        sid, dest, "notice", event.messageId(), event.ircv3Tags())) {
      memoServObserver.traceNotice(sid, event, fromSelf, suppress, dest, "suppressed-duplicate");
      return;
    }

    memoServObserver.observeNotice(sid, event, fromSelf, suppress, dest);

    noticeRenderer.render(
        sid,
        dest,
        event.at(),
        event.from(),
        event.text(),
        spoiler,
        suppress,
        event.messageId(),
        event.ircv3Tags());

    inboundTextAlerts.onNotice(
        sid,
        notice.noticeChannel(),
        event.from(),
        event.text(),
        !fromSelf && !suppress,
        messageDeduplicator.effectiveMessageId(event.messageId(), event.ircv3Tags()));
  }

  private TargetRef resolveNoticeDestination(String sid, TargetRef status, IrcEvent.Notice event) {
    TargetRef dest = null;
    String target = event.target();
    String from = Objects.toString(event.from(), "").trim();
    boolean serverNotice = from.isEmpty() || "server".equalsIgnoreCase(from);
    if (serverNotice) {
      if (target != null && !target.isBlank()) {
        TargetRef noticeTarget = new TargetRef(sid, target);
        if (noticeTarget.isChannel()) {
          dest = noticeTarget;
        }
      }
      if (dest == null) {
        dest = status != null ? status : mediatorTargetUiSupport.safeStatusTarget();
      }
    } else if (target != null && !target.isBlank()) {
      TargetRef noticeTarget = new TargetRef(sid, target);
      if (noticeTarget.isChannel()) {
        dest = noticeTarget;
      }
    }
    if (dest == null) {
      dest = mediatorTargetUiSupport.resolveActiveOrStatus(sid, status);
    }
    return dest;
  }

  private boolean maybeApplyMessageEditFromTaggedLine(
      String sid,
      TargetRef target,
      Instant at,
      String from,
      String text,
      String messageId,
      Map<String, String> ircv3Tags) {
    if (sid == null || sid.isBlank()) {
      return false;
    }
    if (target == null || target.isUiOnly()) {
      return false;
    }
    if (!negotiatedFeaturePort.isExperimentalMessageEditAvailable(sid)) {
      return false;
    }

    String targetMessageId =
        messageMutationRuntimeSupport
            .messageEditFromTags(inboundTagRequest(from, target.target(), ircv3Tags))
            .map(Ircv3MessageMutationPort.MessageEditObservation::messageId)
            .orElse("");
    if (targetMessageId.isBlank()) {
      return false;
    }

    return ui.applyMessageEdit(
        target,
        at,
        Objects.toString(from, "").trim(),
        targetMessageId,
        Objects.toString(text, ""),
        messageId,
        ircv3Tags);
  }

  private void requestVisibleIncomingMessageTranslation(
      TargetRef target,
      TargetRef activeTarget,
      Instant at,
      String fromNick,
      String messageId,
      Map<String, String> ircv3Tags,
      String text) {
    if (!Objects.equals(target, activeTarget)) {
      log.debug(
          "[translation] skipped automatic request for inactive target target={} active={}",
          target,
          activeTarget);
      return;
    }
    String effectiveMessageId = messageDeduplicator.effectiveMessageId(messageId, ircv3Tags);
    try {
      messageTranslationDispatcher.requestIncomingMessageTranslation(
          target, at, fromNick, effectiveMessageId, text);
    } catch (RuntimeException ex) {
      log.warn(
          "[translation] automatic request failed during scheduling target={} msgid={} error={}",
          target,
          effectiveMessageId,
          ex.toString());
    }
  }

  private static Ircv3InboundTagRequest inboundTagRequest(
      String sourceNick, String rawTarget, Map<String, String> tags) {
    return new Ircv3InboundTagRequest("PRIVMSG", sourceNick, rawTarget, java.util.List.of(), tags);
  }

  private void clearRemoteTypingIndicatorsForSender(TargetRef target, String fromNick) {
    if (target == null) {
      return;
    }
    String nick = Objects.toString(fromNick, "").trim();
    if (nick.isEmpty()) {
      return;
    }

    ui.showTypingIndicator(target, nick, "done");
    if (!target.isChannel()) {
      return;
    }

    ui.showTypingActivity(target, "done");
    ui.showUsersTypingIndicator(target, nick, "done");
  }
}

package cafe.woden.ircclient.app.core;

import cafe.woden.ircclient.app.api.InterceptorEventType;
import cafe.woden.ircclient.app.api.IrcEventNotifierPort;
import cafe.woden.ircclient.app.api.NotificationRuleMatch;
import cafe.woden.ircclient.app.api.TrayNotificationsPort;
import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.app.api.UiSettingsPort;
import cafe.woden.ircclient.app.outbound.dcc.OutboundDccCommandService;
import cafe.woden.ircclient.app.translation.MessageTranslationDispatcher;
import cafe.woden.ircclient.ignore.api.InboundIgnorePolicyPort;
import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.irc.ircv3.Ircv3MessageMutationPort;
import cafe.woden.ircclient.irc.ircv3.spi.Ircv3InboundTagRequest;
import cafe.woden.ircclient.irc.port.IrcNegotiatedFeaturePort;
import cafe.woden.ircclient.irc.port.IrcUserInfoEnrichmentPort;
import cafe.woden.ircclient.model.IrcEventNotificationRule;
import cafe.woden.ircclient.model.TargetRef;
import jakarta.annotation.Nullable;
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
  private final TrayNotificationsPort trayNotificationService;
  private final UiSettingsPort uiSettingsPort;
  private final IrcEventNotifierPort ircEventNotifierPort;
  private final MediatorMemoServObserver memoServObserver;
  private final MediatorNoticeRenderer noticeRenderer;
  private final MessageTranslationDispatcher messageTranslationDispatcher;
  private final MediatorTargetUiSupport mediatorTargetUiSupport;
  private final MediatorNotificationSupport mediatorNotificationSupport;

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

    String notificationMessageId =
        messageDeduplicator.effectiveMessageId(event.messageId(), event.ircv3Tags());
    recordRuleMatchIfPresent(
        channel, active, event.from(), event.text(), ruleMatch, notificationMessageId);
    String interceptorMessageId = notificationMessageId;
    recordInterceptorEvent(
        sid,
        event.channel(),
        event.from(),
        event.text(),
        InterceptorEventType.MESSAGE,
        interceptorMessageId);

    if (channelText.mention()) {
      recordInterceptorEvent(
          sid,
          event.channel(),
          event.from(),
          event.text(),
          InterceptorEventType.HIGHLIGHT,
          interceptorMessageId);
      recordMentionHighlight(channel, active, event.from(), event.text(), notificationMessageId);

      if (!mediatorTargetUiSupport.isMutedChannel(channel)) {
        try {
          trayNotificationService.notifyHighlight(sid, event.channel(), event.from(), event.text());
        } catch (Exception ignored) {
        }
      }
    }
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

    String notificationMessageId =
        messageDeduplicator.effectiveMessageId(event.messageId(), event.ircv3Tags());
    recordRuleMatchIfPresent(
        channel, active, event.from(), event.action(), ruleMatch, notificationMessageId);
    String interceptorMessageId = notificationMessageId;
    recordInterceptorEvent(
        sid,
        event.channel(),
        event.from(),
        event.action(),
        InterceptorEventType.ACTION,
        interceptorMessageId);

    if (channelText.mention()) {
      recordInterceptorEvent(
          sid,
          event.channel(),
          event.from(),
          event.action(),
          InterceptorEventType.HIGHLIGHT,
          interceptorMessageId);
      recordMentionHighlight(
          channel, active, event.from(), "* " + event.action(), notificationMessageId);

      if (!mediatorTargetUiSupport.isMutedChannel(channel)) {
        try {
          trayNotificationService.notifyHighlight(
              sid, event.channel(), event.from(), "* " + event.action());
        } catch (Exception ignored) {
        }
      }
    }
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

    String interceptorMessageId =
        messageDeduplicator.effectiveMessageId(event.messageId(), event.ircv3Tags());
    recordInterceptorEvent(
        sid,
        "pm:" + Objects.toString(peer, "").trim(),
        event.from(),
        event.text(),
        InterceptorEventType.PRIVATE_MESSAGE,
        interceptorMessageId);

    if (!fromSelf) {
      String fromNick = Objects.toString(event.from(), "").trim();
      String title = fromNick.isEmpty() ? "Private message" : ("Private message from " + fromNick);
      maybeNotifyInboundPrivateConversation(
          sid,
          fromNick,
          title,
          Objects.toString(event.text(), "").trim(),
          Objects.toString(event.text(), ""));
    }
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

    String interceptorMessageId =
        messageDeduplicator.effectiveMessageId(event.messageId(), event.ircv3Tags());
    recordInterceptorEvent(
        sid,
        "pm:" + Objects.toString(peer, "").trim(),
        event.from(),
        event.action(),
        InterceptorEventType.PRIVATE_ACTION,
        interceptorMessageId);

    if (!fromSelf) {
      String fromNick = Objects.toString(event.from(), "").trim();
      String title = fromNick.isEmpty() ? "Private action" : ("Private action from " + fromNick);
      String body = "* " + Objects.toString(event.action(), "").trim();
      maybeNotifyInboundPrivateConversation(sid, fromNick, title, body, "* " + event.action());
    }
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

    String noticeChannel = notice.noticeChannel();
    String interceptorMessageId =
        messageDeduplicator.effectiveMessageId(event.messageId(), event.ircv3Tags());
    recordInterceptorEvent(
        sid,
        noticeChannel.isBlank() ? "status" : noticeChannel,
        event.from(),
        event.text(),
        InterceptorEventType.NOTICE,
        interceptorMessageId);

    if (!fromSelf && !suppress) {
      String fromNick = Objects.toString(event.from(), "").trim();
      String title = fromNick.isEmpty() ? "Notice" : ("Notice from " + fromNick);
      String channel = noticeChannel.isBlank() ? null : noticeChannel;
      mediatorNotificationSupport.notifyIrcEvent(
          IrcEventNotificationRule.EventType.NOTICE_RECEIVED,
          sid,
          channel,
          fromNick,
          title,
          Objects.toString(event.text(), "").trim());
    }
  }

  public void handleCtcpRequest(
      String sid,
      TargetRef status,
      PreparedServerIrcEvent prepared,
      IrcEvent.CtcpRequestReceived event) {
    PreparedCtcpRequest ctcpRequest = prepared.ctcpRequest();
    String command = ctcpRequest.command();
    String argument = ctcpRequest.argument();
    String ctcpText = ctcpRequest.normalizedText();
    InboundIgnorePolicyPort.Decision decision = ctcpRequest.decision();
    if (decision == InboundIgnorePolicyPort.Decision.HARD_DROP) {
      return;
    }

    if ("DCC".equalsIgnoreCase(command)
        && Objects.toString(event.channel(), "").trim().isEmpty()
        && outboundDccCommandService.handleInboundDccOffer(
            event.at(),
            sid,
            event.from(),
            argument,
            decision == InboundIgnorePolicyPort.Decision.SOFT_SPOILER)) {
      return;
    }

    TargetRef dest = resolveCtcpRequestDestination(sid, status, event);
    maybeMarkPrivateMessagePeerOnlineForCtcp(sid, event, dest);

    StringBuilder renderedBuilder =
        new StringBuilder()
            .append("\u2190 ")
            .append(event.from())
            .append(" CTCP ")
            .append(command.isBlank() ? Objects.toString(event.command(), "").trim() : command);
    if (!argument.isBlank()) {
      renderedBuilder.append(' ').append(argument);
    }
    if (event.channel() != null && !event.channel().isBlank()) {
      renderedBuilder.append(" in ").append(event.channel());
    }
    String rendered = renderedBuilder.toString();

    if (decision == InboundIgnorePolicyPort.Decision.SOFT_SPOILER) {
      mediatorTargetUiSupport.postTo(
          dest, true, target -> ui.appendSpoilerChatAt(target, event.at(), "(ctcp)", rendered));
    } else {
      mediatorTargetUiSupport.postTo(
          dest, true, target -> ui.appendStatusAt(target, event.at(), "(ctcp)", rendered));
    }
    recordInterceptorEvent(
        sid,
        Objects.toString(event.channel(), "").trim().isEmpty() ? "status" : event.channel(),
        event.from(),
        ctcpText.isBlank() ? "CTCP" : ctcpText,
        InterceptorEventType.CTCP,
        "");

    String fromNick = Objects.toString(event.from(), "").trim();
    String channel = Objects.toString(event.channel(), "").trim();
    if (channel.isBlank()) {
      channel = null;
    }
    String title =
        fromNick.isEmpty()
            ? "CTCP request received"
            : ("CTCP from " + fromNick + (channel == null ? "" : (" in " + channel)));
    String body = command.isEmpty() ? "CTCP request" : command;
    if (!argument.isEmpty()) {
      body = body + " " + argument;
    }

    mediatorNotificationSupport.notifyIrcEvent(
        IrcEventNotificationRule.EventType.CTCP_RECEIVED,
        sid,
        channel,
        fromNick,
        title,
        body,
        command,
        argument);
  }

  private void maybeNotifyInboundPrivateConversation(
      String sid, String fromNick, String title, String notifyBody, String trayBody) {
    boolean customPmNotified =
        mediatorNotificationSupport.notifyIrcEvent(
            IrcEventNotificationRule.EventType.PRIVATE_MESSAGE_RECEIVED,
            sid,
            null,
            fromNick,
            title,
            notifyBody);
    boolean pmRulesEnabled =
        ircEventNotifierPort != null
            && ircEventNotifierPort.hasEnabledRuleFor(
                IrcEventNotificationRule.EventType.PRIVATE_MESSAGE_RECEIVED);
    if (!customPmNotified && !pmRulesEnabled) {
      try {
        trayNotificationService.notifyPrivateMessage(sid, fromNick, trayBody);
      } catch (Exception ignored) {
      }
    }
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

  private TargetRef resolveCtcpRequestDestination(
      String sid, TargetRef status, IrcEvent.CtcpRequestReceived event) {
    if (uiSettingsPort.get().ctcpRequestsInActiveTargetEnabled()) {
      return mediatorTargetUiSupport.resolveActiveOrStatus(sid, status);
    }
    if (event.channel() != null && !event.channel().isBlank()) {
      return new TargetRef(sid, event.channel());
    }
    if (event.from() != null && !event.from().isBlank()) {
      return new TargetRef(sid, event.from());
    }
    return status != null ? status : mediatorTargetUiSupport.safeStatusTarget();
  }

  private void maybeMarkPrivateMessagePeerOnlineForCtcp(
      String serverId, IrcEvent.CtcpRequestReceived event, @Nullable TargetRef destination) {
    if (event == null || destination == null) {
      return;
    }
    if (event.channel() != null && !event.channel().isBlank()) {
      return;
    }

    String from = normalizePrivateMessagePeer(event.from());
    if (from.isEmpty()) {
      return;
    }

    String destinationPeer = normalizePrivateMessagePeer(destination.target());
    if (destinationPeer.isEmpty() || !from.equalsIgnoreCase(destinationPeer)) {
      return;
    }

    mediatorTargetUiSupport.markPrivateMessagePeerOnline(serverId, from);
  }

  private void recordRuleMatchIfPresent(
      TargetRef channel,
      TargetRef active,
      String from,
      String text,
      NotificationRuleMatch match,
      String messageId) {
    if (channel == null || match == null) {
      return;
    }
    if (mediatorTargetUiSupport.isMutedChannel(channel)) {
      return;
    }
    if (active == null || !channel.equals(active)) {
      ui.markHighlight(channel);
    }
    ui.recordRuleMatch(
        channel,
        from,
        match.ruleLabel(),
        snippetAround(text, match.start(), match.end()),
        messageId);
  }

  private void recordMentionHighlight(
      TargetRef channel, TargetRef active, String fromNick, String snippet, String messageId) {
    if (channel == null) {
      return;
    }
    if (mediatorTargetUiSupport.isMutedChannel(channel)) {
      return;
    }
    if (active == null || !channel.equals(active)) {
      ui.markHighlight(channel);
    }
    ui.recordHighlight(channel, fromNick, snippet, messageId);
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

  private void recordInterceptorEvent(
      String serverId,
      String target,
      String actorNick,
      String text,
      InterceptorEventType eventType,
      String messageId) {
    mediatorNotificationSupport.recordInterceptorEvent(
        serverId,
        target,
        actorNick,
        mediatorNotificationSupport.learnedHostmaskForNick(serverId, actorNick),
        text,
        eventType,
        messageId);
  }

  private static String normalizePrivateMessagePeer(String raw) {
    String nick = MediatorInboundEventPreparationService.normalizeNickForCompare(raw);
    nick = Objects.toString(nick, "").trim();
    if (nick.isEmpty()) {
      return "";
    }
    if ("server".equalsIgnoreCase(nick)) {
      return "";
    }
    if (nick.startsWith("*")) {
      return "";
    }
    return nick;
  }

  private static String snippetAround(String message, int start, int end) {
    if (message == null) {
      return "";
    }
    int len = message.length();
    if (len == 0) {
      return "";
    }

    int s = Math.max(0, Math.min(start, len));
    int e = Math.max(0, Math.min(end, len));
    if (e < s) {
      int tmp = s;
      s = e;
      e = tmp;
    }

    int context = 70;
    int from = Math.max(0, s - context);
    int to = Math.min(len, e + context);

    String snippet = message.substring(from, to).trim().replaceAll("\\s+", " ");
    if (from > 0) {
      snippet = "…" + snippet;
    }
    if (to < len) {
      snippet = snippet + "…";
    }

    int max = 200;
    if (snippet.length() > max) {
      snippet = snippet.substring(0, max - 1) + "…";
    }
    return snippet;
  }
}

package cafe.woden.ircclient.app.core;

import cafe.woden.ircclient.app.api.InterceptorEventType;
import cafe.woden.ircclient.app.api.IrcEventNotifierPort;
import cafe.woden.ircclient.app.api.NotificationRuleMatch;
import cafe.woden.ircclient.app.api.TrayNotificationsPort;
import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.model.IrcEventNotificationRule;
import cafe.woden.ircclient.model.TargetRef;
import jakarta.annotation.Nullable;
import java.util.Objects;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.jmolecules.architecture.layered.ApplicationLayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Raises highlights, interceptor events and notifications for inbound text already shown. */
@Component
@ApplicationLayer
@RequiredArgsConstructor
public class MediatorInboundTextAlerts {

  private static final Logger log = LoggerFactory.getLogger(MediatorInboundTextAlerts.class);

  private static final int SNIPPET_CONTEXT_CHARS = 70;
  private static final int SNIPPET_MAX_CHARS = 200;

  @NonNull private final UiPort ui;
  @NonNull private final TrayNotificationsPort trayNotifications;
  @NonNull private final IrcEventNotifierPort ircEventNotifier;
  @NonNull private final MediatorTargetUiSupport targetUiSupport;
  @NonNull private final MediatorNotificationSupport notificationSupport;

  /** Handles a channel message or action; {@code type} decides whether it reads as an action. */
  void onChannelText(
      String sid,
      String channelName,
      @Nullable TargetRef active,
      String from,
      String text,
      InterceptorEventType type,
      PreparedChannelText prepared,
      String messageId) {
    TargetRef channel = new TargetRef(sid, channelName);
    boolean muted = targetUiSupport.isMutedChannel(channel);
    NotificationRuleMatch match = prepared.ruleMatch();

    if (match != null && !muted) {
      markHighlightUnlessActive(channel, active);
      ui.recordRuleMatch(
          channel,
          from,
          match.ruleLabel(),
          snippetAround(text, match.start(), match.end()),
          messageId);
    }
    recordInterceptorEvent(sid, channelName, from, text, type, messageId);

    if (!prepared.mention()) {
      return;
    }
    recordInterceptorEvent(sid, channelName, from, text, InterceptorEventType.HIGHLIGHT, messageId);
    if (muted) {
      return;
    }
    String displayText = actionPrefix(type) + text;
    markHighlightUnlessActive(channel, active);
    ui.recordHighlight(channel, from, displayText, messageId);
    try {
      trayNotifications.notifyHighlight(sid, channelName, from, displayText);
    } catch (Exception e) {
      log.debug("[{}] highlight tray notification failed", sid, e);
    }
  }

  /** Handles a private message or action; our own echoes only reach the interceptors. */
  void onPrivateText(
      String sid,
      String peer,
      boolean fromSelf,
      String from,
      String text,
      InterceptorEventType type,
      String messageId) {
    recordInterceptorEvent(
        sid, "pm:" + Objects.toString(peer, "").trim(), from, text, type, messageId);
    if (fromSelf) {
      return;
    }

    String fromNick = Objects.toString(from, "").trim();
    String body = Objects.toString(text, "");
    String prefix = actionPrefix(type);
    String kind = prefix.isEmpty() ? "Private message" : "Private action";
    boolean notifiedByRule =
        notificationSupport.notifyIrcEvent(
            IrcEventNotificationRule.EventType.PRIVATE_MESSAGE_RECEIVED,
            sid,
            null,
            fromNick,
            titleFrom(kind, fromNick),
            prefix + body.trim());
    // Configured rules replace the default tray notification, even when none of them matched.
    if (notifiedByRule
        || ircEventNotifier.hasEnabledRuleFor(
            IrcEventNotificationRule.EventType.PRIVATE_MESSAGE_RECEIVED)) {
      return;
    }
    try {
      trayNotifications.notifyPrivateMessage(sid, fromNick, prefix + body);
    } catch (Exception e) {
      log.debug("[{}] private message tray notification failed", sid, e);
    }
  }

  /** Handles a notice; a blank {@code noticeChannel} means it was not sent to a channel. */
  void onNotice(
      String sid,
      String noticeChannel,
      String from,
      String text,
      boolean notifyUser,
      String messageId) {
    boolean channelNotice = !noticeChannel.isBlank();
    recordInterceptorEvent(
        sid,
        channelNotice ? noticeChannel : "status",
        from,
        text,
        InterceptorEventType.NOTICE,
        messageId);
    if (!notifyUser) {
      return;
    }
    String fromNick = Objects.toString(from, "").trim();
    notificationSupport.notifyIrcEvent(
        IrcEventNotificationRule.EventType.NOTICE_RECEIVED,
        sid,
        channelNotice ? noticeChannel : null,
        fromNick,
        titleFrom("Notice", fromNick),
        Objects.toString(text, "").trim());
  }

  private void markHighlightUnlessActive(TargetRef channel, @Nullable TargetRef active) {
    if (!channel.equals(active)) {
      ui.markHighlight(channel);
    }
  }

  private void recordInterceptorEvent(
      String sid,
      String target,
      String from,
      String text,
      InterceptorEventType type,
      String messageId) {
    notificationSupport.recordInterceptorEvent(
        sid,
        target,
        from,
        notificationSupport.learnedHostmaskForNick(sid, from),
        text,
        type,
        messageId);
  }

  private static String actionPrefix(InterceptorEventType type) {
    return type == InterceptorEventType.ACTION || type == InterceptorEventType.PRIVATE_ACTION
        ? "* "
        : "";
  }

  private static String titleFrom(String kind, String fromNick) {
    return fromNick.isEmpty() ? kind : kind + " from " + fromNick;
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

    int from = Math.max(0, s - SNIPPET_CONTEXT_CHARS);
    int to = Math.min(len, e + SNIPPET_CONTEXT_CHARS);

    String snippet = message.substring(from, to).trim().replaceAll("\\s+", " ");
    if (from > 0) {
      snippet = "…" + snippet;
    }
    if (to < len) {
      snippet = snippet + "…";
    }

    if (snippet.length() > SNIPPET_MAX_CHARS) {
      snippet = snippet.substring(0, SNIPPET_MAX_CHARS - 1) + "…";
    }
    return snippet;
  }
}

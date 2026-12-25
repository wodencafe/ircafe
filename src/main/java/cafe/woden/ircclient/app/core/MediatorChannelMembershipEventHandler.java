package cafe.woden.ircclient.app.core;

import cafe.woden.ircclient.app.api.InterceptorEventType;
import cafe.woden.ircclient.app.api.PresenceEvent;
import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.app.core.mode.InboundModeEventHandler;
import cafe.woden.ircclient.app.outbound.backend.OutboundBackendCapabilityPolicy;
import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.config.api.IrcSessionRuntimeConfigPort;
import cafe.woden.ircclient.config.api.ServerRegistryPort;
import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.irc.port.IrcUserInfoEnrichmentPort;
import cafe.woden.ircclient.model.IrcEventNotificationRule;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.state.api.JoinRoutingPort;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.jmolecules.architecture.layered.ApplicationLayer;
import org.springframework.stereotype.Component;

/** Coordinates channel membership and join-flow side effects extracted from {@link IrcMediator}. */
@Component
@ApplicationLayer
@RequiredArgsConstructor
public class MediatorChannelMembershipEventHandler {
  private static final Duration JOIN_ROUTING_WINDOW = Duration.ofSeconds(15);

  @NonNull private final UiPort ui;
  @NonNull private final ConnectionCoordinator connectionCoordinator;
  @NonNull private final TargetCoordinator targetCoordinator;
  @NonNull private final InboundModeEventHandler inboundModeEventHandler;
  @NonNull private final IrcUserInfoEnrichmentPort userInfoEnrichmentService;
  @NonNull private final JoinRoutingPort joinRoutingState;
  @NonNull private final IrcSessionRuntimeConfigPort runtimeConfig;
  @NonNull private final ServerRegistryPort serverRegistry;
  private final OutboundBackendCapabilityPolicy backendCapabilityPolicy;
  @NonNull private final MediatorTargetUiSupport mediatorTargetUiSupport;
  @NonNull private final MediatorNotificationSupport mediatorNotificationSupport;
  @NonNull private final MediatorAlertNotificationHandler mediatorAlertNotificationHandler;

  public void handleUserJoinedChannel(String sid, IrcEvent.UserJoinedChannel event) {
    mediatorTargetUiSupport.observeChannelActivity(sid, event.channel());
    TargetRef channel = new TargetRef(sid, event.channel());
    ui.ensureTargetExists(channel);
    String joinedNick = Objects.toString(event.nick(), "").trim();
    String joinedHostmask = mediatorNotificationSupport.learnedHostmaskForNick(sid, joinedNick);
    ui.appendPresence(channel, PresenceEvent.join(event.nick(), joinedHostmask));
    String body = (joinedNick.isEmpty() ? "Someone" : joinedNick) + " joined " + event.channel();
    mediatorNotificationSupport.notifyIrcEvent(
        IrcEventNotificationRule.EventType.USER_JOINED,
        sid,
        event.channel(),
        joinedNick,
        "Join in " + event.channel(),
        body);
    mediatorNotificationSupport.recordInterceptorEvent(
        sid,
        event.channel(),
        joinedNick,
        mediatorNotificationSupport.learnedHostmaskForNick(sid, joinedNick),
        body,
        InterceptorEventType.JOIN);
  }

  public void handleUserPartedChannel(String sid, IrcEvent.UserPartedChannel event) {
    mediatorTargetUiSupport.observeChannelActivity(sid, event.channel());
    TargetRef channel = new TargetRef(sid, event.channel());
    ui.ensureTargetExists(channel);
    String targetChannel = Objects.toString(event.channel(), "").trim();
    String nick = Objects.toString(event.nick(), "").trim();
    String hostmask = mediatorNotificationSupport.learnedHostmaskForNick(sid, nick);
    ui.appendPresence(channel, PresenceEvent.part(event.nick(), event.reason(), hostmask));
    String reason = Objects.toString(event.reason(), "").trim();
    String body = (nick.isEmpty() ? "Someone" : nick) + " parted " + targetChannel;
    if (!reason.isEmpty()) {
      body = body + " (" + reason + ")";
    }
    mediatorNotificationSupport.notifyIrcEvent(
        IrcEventNotificationRule.EventType.USER_PARTED,
        sid,
        targetChannel,
        nick,
        "Part in " + targetChannel,
        body);
    mediatorNotificationSupport.recordInterceptorEvent(
        sid,
        targetChannel,
        nick,
        mediatorNotificationSupport.learnedHostmaskForNick(sid, nick),
        body,
        InterceptorEventType.PART);
  }

  public void handleLeftChannel(String sid, IrcEvent.LeftChannel event) {
    TargetRef status = new TargetRef(sid, "status");
    String rendered = "You left " + event.channel();
    String reason = Objects.toString(event.reason(), "").trim();
    if (!reason.isEmpty()) {
      rendered = rendered + " (" + reason + ")";
    }
    String detachedWarning = reason.isEmpty() ? "Removed from channel by server." : reason;

    ui.ensureTargetExists(status);
    ui.appendStatusAt(status, event.at(), "(part)", rendered);
    inboundModeEventHandler.onLeftChannel(sid, event.channel());
    targetCoordinator.onChannelMembershipLost(sid, event.channel(), true, detachedWarning);
  }

  public void handleUserKickedFromChannel(String sid, IrcEvent.UserKickedFromChannel event) {
    TargetRef channel = new TargetRef(sid, event.channel());
    String rendered = renderOtherKick(event.nick(), event.by(), event.reason());
    mediatorTargetUiSupport.postTo(
        channel, true, d -> ui.appendStatusAt(d, event.at(), "(kick)", rendered));
    mediatorNotificationSupport.notifyIrcEvent(
        IrcEventNotificationRule.EventType.KICKED,
        sid,
        event.channel(),
        event.by(),
        "Kick in " + event.channel(),
        rendered);
    mediatorNotificationSupport.recordInterceptorEvent(
        sid,
        event.channel(),
        event.by(),
        mediatorNotificationSupport.learnedHostmaskForNick(sid, event.by()),
        rendered,
        InterceptorEventType.KICK);
  }

  public void handleKickedFromChannel(String sid, IrcEvent.KickedFromChannel event) {
    TargetRef channel = new TargetRef(sid, event.channel());
    TargetRef status = new TargetRef(sid, "status");
    String rendered = renderSelfKick(event.channel(), event.by(), event.reason());

    ui.ensureTargetExists(channel);
    ui.appendErrorAt(channel, event.at(), "(kick)", rendered);
    ui.ensureTargetExists(status);
    ui.appendErrorAt(status, event.at(), "(kick)", rendered);

    inboundModeEventHandler.onLeftChannel(sid, event.channel());
    String by = Objects.toString(event.by(), "").trim();
    String reason = Objects.toString(event.reason(), "").trim();
    String detachedWarning = "Kicked" + (by.isEmpty() ? "" : (" by " + by));
    if (!reason.isEmpty()) {
      detachedWarning = detachedWarning + " (" + reason + ")";
    }
    targetCoordinator.onChannelMembershipLost(sid, event.channel(), true, detachedWarning);
    mediatorNotificationSupport.notifyIrcEvent(
        IrcEventNotificationRule.EventType.YOU_KICKED,
        sid,
        event.channel(),
        event.by(),
        "You were kicked from " + event.channel(),
        rendered);
    mediatorNotificationSupport.recordInterceptorEvent(
        sid,
        event.channel(),
        event.by(),
        mediatorNotificationSupport.learnedHostmaskForNick(sid, event.by()),
        rendered,
        InterceptorEventType.KICK);
  }

  public void handleUserQuitChannel(String sid, IrcEvent.UserQuitChannel event) {
    mediatorTargetUiSupport.observeChannelActivity(sid, event.channel());
    mediatorTargetUiSupport.markPrivateMessagePeerOffline(sid, event.nick());
    TargetRef channel = new TargetRef(sid, event.channel());
    ui.ensureTargetExists(channel);
    String targetChannel = Objects.toString(event.channel(), "").trim();
    String nick = Objects.toString(event.nick(), "").trim();
    String hostmask = mediatorNotificationSupport.learnedHostmaskForNick(sid, nick);
    ui.appendPresence(channel, PresenceEvent.quit(event.nick(), event.reason(), hostmask));
    String reason = Objects.toString(event.reason(), "").trim();
    String body = (nick.isEmpty() ? "Someone" : nick) + " quit";
    if (!reason.isEmpty()) {
      body = body + " (" + reason + ")";
    }
    if (!targetChannel.isEmpty()) {
      body = body + " while in " + targetChannel;
    }
    mediatorNotificationSupport.notifyIrcEvent(
        IrcEventNotificationRule.EventType.USER_QUIT,
        sid,
        targetChannel,
        nick,
        "Quit" + (targetChannel.isEmpty() ? "" : " in " + targetChannel),
        body);
    mediatorNotificationSupport.recordInterceptorEvent(
        sid,
        targetChannel,
        nick,
        mediatorNotificationSupport.learnedHostmaskForNick(sid, nick),
        body,
        InterceptorEventType.QUIT);
    mediatorAlertNotificationHandler.maybeNotifyUserKlineFromQuit(sid, event);
    mediatorAlertNotificationHandler.maybeNotifyNetsplitDetected(sid, event);
  }

  public void handleUserNickChangedChannel(String sid, IrcEvent.UserNickChangedChannel event) {
    mediatorTargetUiSupport.observeChannelActivity(sid, event.channel());
    TargetRef channel = new TargetRef(sid, event.channel());
    ui.ensureTargetExists(channel);
    ui.appendPresence(channel, PresenceEvent.nick(event.oldNick(), event.newNick()));
    String targetChannel = Objects.toString(event.channel(), "").trim();
    String oldNick = Objects.toString(event.oldNick(), "").trim();
    String newNick = Objects.toString(event.newNick(), "").trim();
    String body =
        (oldNick.isEmpty() ? "(unknown)" : oldNick)
            + " is now known as "
            + (newNick.isEmpty() ? "(unknown)" : newNick)
            + (targetChannel.isEmpty() ? "" : " in " + targetChannel);
    mediatorNotificationSupport.notifyIrcEvent(
        IrcEventNotificationRule.EventType.USER_NICK_CHANGED,
        sid,
        targetChannel,
        oldNick,
        "Nick changed" + (targetChannel.isEmpty() ? "" : " in " + targetChannel),
        body);
    mediatorNotificationSupport.recordInterceptorEvent(
        sid,
        targetChannel,
        oldNick,
        mediatorNotificationSupport.learnedHostmaskForNick(sid, oldNick),
        body,
        InterceptorEventType.NICK);
  }

  public void handleChannelRedirected(String sid, IrcEvent.ChannelRedirected event) {
    String fromChannel = Objects.toString(event.fromChannel(), "").trim();
    String toChannel = Objects.toString(event.toChannel(), "").trim();
    if (fromChannel.isEmpty() || toChannel.isEmpty()) {
      return;
    }

    TargetRef origin = joinRoutingState.recentOriginIfFresh(sid, fromChannel, JOIN_ROUTING_WINDOW);
    if (origin != null) {
      joinRoutingState.rememberOrigin(sid, toChannel, origin);
    }
    joinRoutingState.clear(sid, fromChannel);

    if (!isQuasselCoreServer(sid)) {
      runtimeConfig.rememberJoinedChannel(sid, toChannel);
    }
    targetCoordinator.joinChannel(new TargetRef(sid, toChannel));
  }

  public void handleJoinedChannel(String sid, IrcEvent.JoinedChannel event) {
    TargetRef channel = new TargetRef(sid, event.channel());
    TargetRef joinOrigin =
        joinRoutingState.recentOriginIfFresh(sid, event.channel(), JOIN_ROUTING_WINDOW);
    joinRoutingState.clear(sid, event.channel());
    connectionCoordinator.noteJoinedChannel(sid, event.channel());

    if (!targetCoordinator.onJoinedChannel(sid, event.channel())) {
      connectionCoordinator.clearJoinedChannelObservation(sid, event.channel());
      TargetRef status = new TargetRef(sid, "status");
      ui.ensureTargetExists(status);
      ui.appendStatusAt(
          status,
          event.at(),
          "(join)",
          "Stayed disconnected from "
              + event.channel()
              + " (right-click channel and choose Reconnect).");
      return;
    }

    if (!isQuasselCoreServer(sid)) {
      runtimeConfig.rememberJoinedChannel(sid, event.channel());
      targetCoordinator.syncRuntimeAutoJoinForReconnect(sid);
    }
    inboundModeEventHandler.onJoinedChannel(sid, event.channel());
    userInfoEnrichmentService.enqueueWhoChannelPrioritized(sid, event.channel());

    ui.ensureTargetExists(channel);
    ui.appendStatus(channel, "(join)", "Joined " + event.channel());
    if (joinOrigin != null) {
      ui.selectTarget(channel);
    }
  }

  public void handleJoinFailed(String sid, TargetRef status, IrcEvent.JoinFailed event) {
    TargetRef origin =
        joinRoutingState.recentOriginIfFresh(sid, event.channel(), JOIN_ROUTING_WINDOW);
    joinRoutingState.clear(sid, event.channel());

    TargetRef dest = origin;
    if (dest == null) {
      dest = mediatorTargetUiSupport.resolveActiveOrStatus(sid, status);
    }
    if (dest == null) {
      dest = mediatorTargetUiSupport.safeStatusTarget();
    }

    String message = Objects.toString(event.message(), "").trim();
    if (message.isEmpty()) {
      message = "Join failed";
    }

    String rendered;
    String messageLower = message.toLowerCase(java.util.Locale.ROOT);
    if (messageLower.startsWith("cannot join")) {
      rendered = message + " [" + event.code() + "]";
    } else {
      rendered = "Cannot join " + event.channel() + " [" + event.code() + "]: " + message;
    }

    ui.ensureTargetExists(dest);
    ui.appendError(dest, "(join)", rendered);
    if (status != null && !dest.equals(status)) {
      ui.appendError(status, "(join)", rendered);
    }
  }

  private boolean isQuasselCoreServer(String serverId) {
    String sid = Objects.toString(serverId, "").trim();
    if (sid.isEmpty()) {
      return false;
    }
    if (backendCapabilityPolicy != null) {
      return backendCapabilityPolicy.supportsQuasselCoreCommands(sid);
    }
    if (serverRegistry == null) {
      return false;
    }
    try {
      Optional<IrcProperties.Server> configured = serverRegistry.find(sid);
      if (configured == null || configured.isEmpty()) {
        return false;
      }
      return IrcProperties.Server.Backend.QUASSEL_CORE
          .token()
          .equals(configured.orElseThrow().backendId());
    } catch (Exception ignored) {
      return false;
    }
  }

  private static String renderOtherKick(String nick, String by, String reason) {
    String targetNick = Objects.toString(nick, "").trim();
    String actor = Objects.toString(by, "").trim();
    String detail = Objects.toString(reason, "").trim();
    if (targetNick.isEmpty()) {
      targetNick = "(unknown)";
    }
    if (actor.isEmpty()) {
      actor = "server";
    }
    String base = targetNick + " was kicked by " + actor;
    return detail.isEmpty() ? base : base + " (" + detail + ")";
  }

  private static String renderSelfKick(String channel, String by, String reason) {
    String targetChannel = Objects.toString(channel, "").trim();
    String actor = Objects.toString(by, "").trim();
    String detail = Objects.toString(reason, "").trim();
    if (targetChannel.isEmpty()) {
      targetChannel = "(unknown channel)";
    }
    if (actor.isEmpty()) {
      actor = "server";
    }
    String base = "You were kicked from " + targetChannel + " by " + actor;
    return detail.isEmpty() ? base : base + " (" + detail + ")";
  }
}

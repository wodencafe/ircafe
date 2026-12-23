package cafe.woden.ircclient.app.core;

import cafe.woden.ircclient.app.api.InterceptorEventType;
import cafe.woden.ircclient.app.api.IrcEventNotifierPort;
import cafe.woden.ircclient.app.api.TrayNotificationsPort;
import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.irc.port.IrcMediatorInteractionPort;
import cafe.woden.ircclient.model.IrcEventNotificationRule;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.state.api.PendingInvitePort;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.jmolecules.architecture.layered.ApplicationLayer;
import org.springframework.stereotype.Component;

/** Coordinates invite handling side effects extracted from {@link IrcMediator}. */
@Component
@ApplicationLayer
@RequiredArgsConstructor
public class MediatorInviteEventHandler {

  private final IrcMediatorInteractionPort irc;
  private final UiPort ui;
  private final PendingInvitePort pendingInviteState;
  private final TrayNotificationsPort trayNotificationService;
  private final ConnectionCoordinator connectionCoordinator;
  private final IrcEventNotifierPort ircEventNotifierPort;
  private final MediatorTargetUiSupport mediatorTargetUiSupport;
  private final MediatorNotificationSupport mediatorNotificationSupport;

  public void handleInvitedToChannel(
      CompositeDisposable disposables,
      String sid,
      TargetRef status,
      IrcEvent.InvitedToChannel event) {
    TargetRef dest = status;
    String inviter = Objects.toString(event.from(), "").trim();
    if (inviter.isEmpty()) {
      inviter = "server";
    }
    String channel = Objects.toString(event.channel(), "").trim();
    if (channel.isEmpty()) {
      String invalidLine = inviter + " sent an invalid invite.";
      mediatorTargetUiSupport.postTo(
          dest, true, d -> ui.appendStatusAt(d, event.at(), "(invite)", invalidLine));
      mediatorNotificationSupport.recordInterceptorEvent(
          sid,
          "status",
          inviter,
          mediatorNotificationSupport.learnedHostmaskForNick(sid, inviter),
          invalidLine,
          InterceptorEventType.INVITE);
      return;
    }

    String invitee = Objects.toString(event.invitee(), "").trim();
    String selfNick = irc.currentNick(sid).orElse("");
    boolean isSelfInvite =
        invitee.isBlank() || (!selfNick.isBlank() && invitee.equalsIgnoreCase(selfNick));

    if (!isSelfInvite) {
      String rendered = inviter + " invited " + invitee + " to " + channel;
      mediatorTargetUiSupport.postTo(
          dest, true, d -> ui.appendStatusAt(d, event.at(), "(invite-notify)", rendered));
      mediatorNotificationSupport.recordInterceptorEvent(
          sid,
          channel,
          inviter,
          mediatorNotificationSupport.learnedHostmaskForNick(sid, inviter),
          rendered,
          InterceptorEventType.INVITE);
      return;
    }

    PendingInvitePort.RecordResult recorded =
        pendingInviteState.record(
            event.at(), sid, channel, inviter, invitee, event.reason(), event.inviteNotify());
    PendingInvitePort.PendingInvite invite = recorded.invite();
    TargetRef inviteStatus = new TargetRef(sid, "status");

    if (recorded.collapsed()) {
      String rendered =
          inviter + " invited you to " + channel + " (repeated x" + invite.repeatCount() + ")";
      mediatorTargetUiSupport.postTo(
          dest, true, d -> ui.appendStatusAt(d, event.at(), "(invite)", rendered));
      return;
    }

    String reason = Objects.toString(invite.reason(), "").trim();
    String rendered = inviter + " invited you to " + channel + " on " + sid;
    if (!reason.isEmpty()) {
      rendered = rendered + " (" + reason + ")";
    }
    String actions =
        "Actions: /invjoin "
            + invite.id()
            + " | /join -i"
            + " | /invignore "
            + invite.id()
            + " | /invwhois "
            + invite.id()
            + " | /invblock "
            + invite.id()
            + " | /invites";

    String finalRendered = rendered;
    mediatorTargetUiSupport.postTo(
        dest,
        true,
        d -> {
          ui.appendStatusAt(d, event.at(), "(invite)", finalRendered);
          ui.appendStatus(d, "(invite)", actions);
        });
    mediatorNotificationSupport.recordInterceptorEvent(
        sid,
        channel,
        inviter,
        mediatorNotificationSupport.learnedHostmaskForNick(sid, inviter),
        finalRendered,
        InterceptorEventType.INVITE);

    maybeNotifyInviteReceived(sid, channel, inviter, reason, finalRendered);
    maybeAutoJoinInvite(disposables, sid, channel, inviteStatus, invite);
  }

  private void maybeNotifyInviteReceived(
      String sid, String channel, String inviter, String reason, String rendered) {
    boolean customInviteNotified =
        mediatorNotificationSupport.notifyIrcEvent(
            IrcEventNotificationRule.EventType.INVITE_RECEIVED,
            sid,
            channel,
            inviter,
            "Invite" + (channel.isBlank() ? "" : " to " + channel),
            rendered);
    boolean inviteRulesEnabled =
        ircEventNotifierPort != null
            && ircEventNotifierPort.hasEnabledRuleFor(
                IrcEventNotificationRule.EventType.INVITE_RECEIVED);
    if (!customInviteNotified
        && !inviteRulesEnabled
        && !mediatorTargetUiSupport.isMutedChannel(sid, channel)) {
      try {
        trayNotificationService.notifyInvite(sid, channel, inviter, reason);
      } catch (Exception ignored) {
      }
    }
  }

  private void maybeAutoJoinInvite(
      CompositeDisposable disposables,
      String sid,
      String channel,
      TargetRef inviteStatus,
      PendingInvitePort.PendingInvite invite) {
    if (!pendingInviteState.inviteAutoJoinEnabled()) {
      return;
    }
    if (!connectionCoordinator.isConnected(sid)) {
      ui.appendStatus(inviteStatus, "(invite)", "Auto-join is enabled, but you are not connected.");
      return;
    }
    if (containsCrlf(channel)) {
      ui.appendStatus(inviteStatus, "(invite)", "Refusing to auto-join malformed invite channel.");
      return;
    }

    ui.appendStatus(inviteStatus, "(invite)", "Auto-join enabled, joining " + channel + "...");
    disposables.add(
        irc.joinChannel(sid, channel)
            .subscribe(
                () -> pendingInviteState.remove(invite.id()),
                err -> ui.appendError(inviteStatus, "(invite-error)", String.valueOf(err))));
  }

  private static boolean containsCrlf(String value) {
    return value != null && (value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0);
  }
}

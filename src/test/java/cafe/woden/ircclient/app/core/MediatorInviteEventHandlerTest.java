package cafe.woden.ircclient.app.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.IrcEventNotifierPort;
import cafe.woden.ircclient.app.api.TrayNotificationsPort;
import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.irc.port.IrcMediatorInteractionPort;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.state.api.PendingInvitePort;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import io.reactivex.rxjava3.subjects.CompletableSubject;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MediatorInviteEventHandlerTest {

  private static final Instant AT = Instant.parse("2026-04-01T21:10:00Z");
  private static final TargetRef STATUS = new TargetRef("libera", "status");

  private final IrcMediatorInteractionPort irc = mock(IrcMediatorInteractionPort.class);
  private final PendingInvitePort pendingInvites = mock(PendingInvitePort.class);
  private final TrayNotificationsPort tray = mock(TrayNotificationsPort.class);
  private final ConnectionCoordinator connections = mock(ConnectionCoordinator.class);
  private final MediatorTargetUiSupport targetUiSupport = mock(MediatorTargetUiSupport.class);
  private final MediatorInviteEventHandler handler =
      new MediatorInviteEventHandler(
          irc,
          mock(UiPort.class),
          pendingInvites,
          tray,
          connections,
          mock(IrcEventNotifierPort.class),
          targetUiSupport,
          mock(MediatorNotificationSupport.class));

  private final CompositeDisposable disposables = new CompositeDisposable();
  private final CompletableSubject join = CompletableSubject.create();

  @BeforeEach
  void receiveAnInviteForMe() {
    when(irc.currentNick("libera")).thenReturn(Optional.of("me"));
    when(irc.joinChannel("libera", "#ircafe")).thenReturn(join);
    when(connections.isConnected("libera")).thenReturn(true);
    PendingInvitePort.PendingInvite invite =
        new PendingInvitePort.PendingInvite(
            7, AT, AT, "libera", "#ircafe", "alice", "me", "", false, 1);
    when(pendingInvites.record(any(), any(), any(), any(), any(), any(), anyBoolean()))
        .thenReturn(new PendingInvitePort.RecordResult(invite, false));
  }

  @Test
  void anAutoJoinedInviteIsForgottenOnceTheJoinSucceeds() {
    when(pendingInvites.inviteAutoJoinEnabled()).thenReturn(true);

    handleInvite();
    assertEquals(1, disposables.size());
    verify(pendingInvites, never()).remove(7);

    join.onComplete();
    verify(pendingInvites).remove(7);
  }

  @Test
  void stoppingTheMediatorCancelsAnAutoJoinInProgress() {
    when(pendingInvites.inviteAutoJoinEnabled()).thenReturn(true);

    handleInvite();
    assertTrue(join.hasObservers());

    disposables.dispose();
    assertFalse(join.hasObservers());
  }

  @Test
  void withoutAutoJoinTheInviteOnlyNotifies() {
    handleInvite();

    verify(irc, never()).joinChannel(any(), any());
    verify(tray).notifyInvite("libera", "#ircafe", "alice", "");
  }

  @Test
  void anInviteToAMutedChannelRaisesNoTrayNotification() {
    when(targetUiSupport.isMutedChannel("libera", "#ircafe")).thenReturn(true);

    handleInvite();

    verify(tray, never()).notifyInvite(any(), any(), any(), any());
  }

  private void handleInvite() {
    handler.handleInvitedToChannel(
        disposables,
        "libera",
        STATUS,
        new IrcEvent.InvitedToChannel(AT, "#ircafe", "alice", "me", "", false));
  }
}

package cafe.woden.ircclient.app.core;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.InterceptorEventType;
import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.app.api.UiSettingsPort;
import cafe.woden.ircclient.app.api.UiSettingsSnapshotTestFixtures;
import cafe.woden.ircclient.app.outbound.dcc.OutboundDccCommandService;
import cafe.woden.ircclient.ignore.api.InboundIgnorePolicyPort.Decision;
import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.model.IrcEventNotificationRule;
import cafe.woden.ircclient.model.TargetRef;
import java.time.Instant;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MediatorCtcpRequestEventHandlerTest {

  private static final Instant AT = Instant.parse("2026-04-01T21:10:00Z");
  private static final TargetRef STATUS = new TargetRef("libera", "status");
  private static final TargetRef ACTIVE = new TargetRef("libera", "#active");
  private static final TargetRef CHANNEL = new TargetRef("libera", "#ircafe");
  private static final TargetRef ALICE = new TargetRef("libera", "alice");

  private final UiPort ui = mock(UiPort.class);
  private final OutboundDccCommandService dcc = mock(OutboundDccCommandService.class);
  private final UiSettingsPort settings = mock(UiSettingsPort.class);
  private final MediatorTargetUiSupport targetUiSupport = mock(MediatorTargetUiSupport.class);
  private final MediatorNotificationSupport notifications = mock(MediatorNotificationSupport.class);
  private final MediatorCtcpRequestEventHandler handler =
      new MediatorCtcpRequestEventHandler(ui, dcc, settings, targetUiSupport, notifications);

  @BeforeEach
  void postDirectly() {
    showInActiveTarget(false);
    when(targetUiSupport.resolveActiveOrStatus("libera", STATUS)).thenReturn(ACTIVE);
    doAnswer(
            inv -> {
              Consumer<TargetRef> write = inv.getArgument(2);
              write.accept(inv.getArgument(0));
              return null;
            })
        .when(targetUiSupport)
        .postTo(any(), anyBoolean(), any());
  }

  @Test
  void aPrivateRequestIsShownInTheSendersConversation() {
    handle("alice", null, "PING", "123", Decision.ALLOW);

    verify(ui).appendStatusAt(ALICE, AT, "(ctcp)", "\u2190 alice CTCP PING 123");
    verify(targetUiSupport).markPrivateMessagePeerOnline("libera", "alice");
    verify(notifications)
        .recordInterceptorEvent(
            "libera", "status", "alice", null, "PING 123", InterceptorEventType.CTCP, "");
    verify(notifications)
        .notifyIrcEvent(
            IrcEventNotificationRule.EventType.CTCP_RECEIVED,
            "libera",
            null,
            "alice",
            "CTCP from alice",
            "PING 123",
            "PING",
            "123");
  }

  @Test
  void aChannelRequestIsShownInTheChannel() {
    handle("alice", "#ircafe", "VERSION", "", Decision.ALLOW);

    verify(ui).appendStatusAt(CHANNEL, AT, "(ctcp)", "\u2190 alice CTCP VERSION in #ircafe");
    verify(targetUiSupport, never()).markPrivateMessagePeerOnline(any(), any());
    verify(notifications)
        .recordInterceptorEvent(
            "libera", "#ircafe", "alice", null, "VERSION", InterceptorEventType.CTCP, "");
    verify(notifications)
        .notifyIrcEvent(
            IrcEventNotificationRule.EventType.CTCP_RECEIVED,
            "libera",
            "#ircafe",
            "alice",
            "CTCP from alice in #ircafe",
            "VERSION",
            "VERSION",
            "");
  }

  @Test
  void theActiveTargetSettingWinsAndDoesNotMarkThePeerOnline() {
    showInActiveTarget(true);

    handle("alice", null, "VERSION", "", Decision.ALLOW);

    verify(ui).appendStatusAt(ACTIVE, AT, "(ctcp)", "\u2190 alice CTCP VERSION");
    verify(targetUiSupport, never()).markPrivateMessagePeerOnline(any(), any());
  }

  @ParameterizedTest
  @ValueSource(strings = {"server", "*status"})
  void serversAndBouncerPseudoUsersAreNeverMarkedOnline(String from) {
    handle(from, null, "VERSION", "", Decision.ALLOW);

    verify(targetUiSupport, never()).markPrivateMessagePeerOnline(any(), any());
  }

  @Test
  void softIgnoredRequestsAreShownAsSpoilers() {
    handle("alice", null, "VERSION", "", Decision.SOFT_SPOILER);

    verify(ui).appendSpoilerChatAt(ALICE, AT, "(ctcp)", "\u2190 alice CTCP VERSION");
    verify(ui, never()).appendStatusAt(any(), any(), any(), any());
  }

  @Test
  void hardIgnoredRequestsDoNothing() {
    handle("alice", null, "DCC", "SEND file", Decision.HARD_DROP);

    verifyNoInteractions(ui, dcc, notifications);
  }

  @Test
  void anAcceptedPrivateDccOfferIsLeftToTheDccService() {
    when(dcc.handleInboundDccOffer(AT, "libera", "alice", "SEND file", true)).thenReturn(true);

    handle("alice", null, "dcc", "SEND file", Decision.SOFT_SPOILER);

    verifyNoInteractions(ui, notifications);
  }

  @Test
  void unrecognizedOrChannelDccRequestsAreShownLikeAnyOther() {
    handle("alice", null, "DCC", "NOPE", Decision.ALLOW);
    handle("alice", "#ircafe", "DCC", "SEND file", Decision.ALLOW);

    verify(dcc).handleInboundDccOffer(AT, "libera", "alice", "NOPE", false);
    verify(dcc, never()).handleInboundDccOffer(AT, "libera", "alice", "SEND file", false);
    verify(ui).appendStatusAt(ALICE, AT, "(ctcp)", "\u2190 alice CTCP DCC NOPE");
    verify(ui).appendStatusAt(CHANNEL, AT, "(ctcp)", "\u2190 alice CTCP DCC SEND file in #ircafe");
  }

  private void showInActiveTarget(boolean enabled) {
    when(settings.get())
        .thenReturn(
            UiSettingsSnapshotTestFixtures.builder()
                .ctcpRequestsInActiveTargetEnabled(enabled)
                .build());
  }

  private void handle(
      String from, String channel, String command, String argument, Decision decision) {
    PreparedServerIrcEvent prepared = mock(PreparedServerIrcEvent.class);
    when(prepared.ctcpRequest())
        .thenReturn(
            new PreparedCtcpRequest(
                command, argument, (command + " " + argument).trim(), decision));
    handler.handleCtcpRequest(
        "libera",
        STATUS,
        prepared,
        new IrcEvent.CtcpRequestReceived(AT, from, command, argument, channel));
  }
}

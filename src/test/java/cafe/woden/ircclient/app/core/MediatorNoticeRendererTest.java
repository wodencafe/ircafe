package cafe.woden.ircclient.app.core;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.matches;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.state.api.CtcpRoutingPort;
import cafe.woden.ircclient.state.api.CtcpRoutingPort.PendingCtcp;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class MediatorNoticeRendererTest {

  private static final Instant AT = Instant.parse("2026-04-01T21:10:00Z");
  private static final TargetRef STATUS = new TargetRef("libera", "status");
  private static final TargetRef CHANNEL = new TargetRef("libera", "#ircafe");
  private static final Map<String, String> TAGS = Map.of("msgid", "m1");

  private final UiPort ui = mock(UiPort.class);
  private final TargetCoordinator targetCoordinator = mock(TargetCoordinator.class);
  private final CtcpRoutingPort ctcpRouting = mock(CtcpRoutingPort.class);
  private final MediatorTargetUiSupport targetUiSupport = mock(MediatorTargetUiSupport.class);
  private final MediatorNoticeRenderer renderer =
      new MediatorNoticeRenderer(
          ui,
          targetCoordinator,
          ctcpRouting,
          mock(MediatorInboundEventPreparationService.class, CALLS_REAL_METHODS),
          targetUiSupport);

  @Test
  void plainNoticesKeepTheirMessageIdentity() {
    render("hello", false, false);
    render("hidden", true, false);

    verify(ui).appendNoticeAt(STATUS, AT, "(notice) bob", "hello", "m1", TAGS);
    verify(ui).appendSpoilerChatAt(STATUS, AT, "(notice) bob", "hidden", "m1", TAGS);
    verifyNoInteractions(ctcpRouting);
  }

  @Test
  void suppressedNoticesRenderNothing() {
    render("hello", false, true);

    verifyNoInteractions(ui);
  }

  @ParameterizedTest
  @CsvSource({
    "VERSION IRCafe 1, bob VERSION: IRCafe 1",
    "VERSION, bob VERSION: (no version)",
    "TIME, bob TIME: (no time)",
    "PING, bob PING: (no payload)",
    "PING 123 456, bob PING: 123 456",
    "finger bob, bob FINGER: bob",
    "FINGER, bob FINGER"
  })
  void unrequestedCtcpRepliesGoToTheNoticeTarget(String body, String rendered) {
    render(ctcp(body), false, false);

    verify(ui).ensureTargetExists(STATUS);
    verify(ui).appendStatusAt(STATUS, AT, "(ctcp)", rendered);
    verify(ui).markUnread(STATUS);
  }

  @Test
  void aRequestedReplyGoesBackToTheTargetThatAsked() {
    when(ctcpRouting.remove("libera", "bob", "VERSION", null))
        .thenReturn(new PendingCtcp(CHANNEL, 0L));
    when(targetCoordinator.getActiveTarget()).thenReturn(CHANNEL);

    render(ctcp("VERSION IRCafe"), false, false);

    verify(ui).appendStatusAt(CHANNEL, AT, "(ctcp)", "bob VERSION: IRCafe");
    verify(ui, never()).markUnread(any());
  }

  @Test
  void aPingReplyIsMatchedByItsTokenAndShowsTheRoundTrip() {
    when(ctcpRouting.remove("libera", "bob", "PING", "123"))
        .thenReturn(new PendingCtcp(CHANNEL, System.currentTimeMillis()));
    when(targetUiSupport.isMutedChannel(CHANNEL)).thenReturn(true);

    render(ctcp("PING 123 456"), true, false);

    verify(ui)
        .appendSpoilerChatAt(eq(CHANNEL), eq(AT), eq("(ctcp)"), matches("bob PING reply: \\d+ms"));
    verify(ui, never()).markUnread(any());
  }

  @Test
  void aSuppressedReplyStillCompletesItsRequest() {
    render(ctcp("VERSION IRCafe"), false, true);

    verify(ctcpRouting).remove("libera", "bob", "VERSION", null);
    verifyNoInteractions(ui);
  }

  private void render(String text, boolean spoiler, boolean suppress) {
    renderer.render("libera", STATUS, AT, "bob", text, spoiler, suppress, "m1", TAGS);
  }

  private static String ctcp(String body) {
    return "\u0001" + body + "\u0001";
  }
}

package cafe.woden.ircclient.app.core;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.InterceptorEventType;
import cafe.woden.ircclient.app.api.IrcEventNotifierPort;
import cafe.woden.ircclient.app.api.NotificationRuleMatch;
import cafe.woden.ircclient.app.api.TrayNotificationsPort;
import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.ignore.api.InboundIgnorePolicyPort.Decision;
import cafe.woden.ircclient.model.IrcEventNotificationRule.EventType;
import cafe.woden.ircclient.model.TargetRef;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class MediatorInboundTextAlertsTest {

  private static final TargetRef CHANNEL = new TargetRef("libera", "#ircafe");
  private static final TargetRef OTHER = new TargetRef("libera", "#other");

  private final UiPort ui = mock(UiPort.class);
  private final TrayNotificationsPort tray = mock(TrayNotificationsPort.class);
  private final IrcEventNotifierPort notifier = mock(IrcEventNotifierPort.class);
  private final MediatorTargetUiSupport targetUiSupport = mock(MediatorTargetUiSupport.class);
  private final MediatorNotificationSupport notifications = mock(MediatorNotificationSupport.class);
  private final MediatorInboundTextAlerts alerts =
      new MediatorInboundTextAlerts(ui, tray, notifier, targetUiSupport, notifications);

  @Test
  void ordinaryChannelTextOnlyReachesTheInterceptors() {
    channelText(OTHER, "hi", InterceptorEventType.MESSAGE, null, false);

    verifyIntercepted("#ircafe", "hi", InterceptorEventType.MESSAGE);
    verifyNoInteractions(ui, tray);
  }

  @Test
  void aMentionHighlightsTheChannelAndNotifies() {
    channelText(OTHER, "hi me", InterceptorEventType.MESSAGE, null, true);

    verifyIntercepted("#ircafe", "hi me", InterceptorEventType.HIGHLIGHT);
    verify(ui).markHighlight(CHANNEL);
    verify(ui).recordHighlight(CHANNEL, "alice", "hi me", "m1");
    verify(tray).notifyHighlight("libera", "#ircafe", "alice", "hi me");
  }

  @Test
  void aMentionInAnActionIsShownAsAnAction() {
    channelText(OTHER, "waves at me", InterceptorEventType.ACTION, null, true);

    verifyIntercepted("#ircafe", "waves at me", InterceptorEventType.ACTION);
    verify(ui).recordHighlight(CHANNEL, "alice", "* waves at me", "m1");
    verify(tray).notifyHighlight("libera", "#ircafe", "alice", "* waves at me");
  }

  @Test
  void theActiveChannelIsRecordedButNotMarkedHighlighted() {
    channelText(CHANNEL, "hi me", InterceptorEventType.MESSAGE, match(0, 2), true);

    verify(ui, never()).markHighlight(any());
    verify(ui).recordRuleMatch(CHANNEL, "alice", "greeting", "hi me", "m1");
    verify(ui).recordHighlight(CHANNEL, "alice", "hi me", "m1");
  }

  @Test
  void aMutedChannelStillReachesTheInterceptorsButAlertsNobody() {
    when(targetUiSupport.isMutedChannel(CHANNEL)).thenReturn(true);

    channelText(OTHER, "hi me", InterceptorEventType.MESSAGE, match(0, 2), true);

    verifyIntercepted("#ircafe", "hi me", InterceptorEventType.MESSAGE);
    verifyIntercepted("#ircafe", "hi me", InterceptorEventType.HIGHLIGHT);
    verifyNoInteractions(ui, tray);
  }

  @Test
  void longRuleMatchesAreCutToTheTextAroundTheMatch() {
    String text = "a".repeat(100) + "MATCH" + "b".repeat(100);

    channelText(OTHER, text, InterceptorEventType.MESSAGE, match(100, 105), false);

    ArgumentCaptor<String> snippet = ArgumentCaptor.forClass(String.class);
    verify(ui)
        .recordRuleMatch(eq(CHANNEL), eq("alice"), eq("greeting"), snippet.capture(), eq("m1"));
    assertEquals("…" + "a".repeat(70) + "MATCH" + "b".repeat(70) + "…", snippet.getValue());
  }

  @Test
  void ruleMatchesNeverExceedTheSnippetLimit() {
    channelText(OTHER, "a".repeat(500), InterceptorEventType.MESSAGE, match(0, 400), false);

    ArgumentCaptor<String> snippet = ArgumentCaptor.forClass(String.class);
    verify(ui).recordRuleMatch(any(), any(), any(), snippet.capture(), any());
    assertEquals(200, snippet.getValue().length());
    assertTrue(snippet.getValue().endsWith("…"));
  }

  @Test
  void aPrivateMessageUsesTheTrayWhenNoRuleIsConfigured() {
    privateText(false, "hello", InterceptorEventType.PRIVATE_MESSAGE);

    verifyIntercepted("pm:alice", "hello", InterceptorEventType.PRIVATE_MESSAGE);
    verifyNotified(EventType.PRIVATE_MESSAGE_RECEIVED, "Private message from alice", "hello");
    verify(tray).notifyPrivateMessage("libera", "alice", "hello");
  }

  @Test
  void aPrivateActionIsShownAsAnAction() {
    privateText(false, "waves", InterceptorEventType.PRIVATE_ACTION);

    verifyIntercepted("pm:alice", "waves", InterceptorEventType.PRIVATE_ACTION);
    verifyNotified(EventType.PRIVATE_MESSAGE_RECEIVED, "Private action from alice", "* waves");
    verify(tray).notifyPrivateMessage("libera", "alice", "* waves");
  }

  @Test
  void configuredRulesReplaceTheTrayEvenWhenNoneMatched() {
    when(notifier.hasEnabledRuleFor(EventType.PRIVATE_MESSAGE_RECEIVED)).thenReturn(true);

    privateText(false, "hello", InterceptorEventType.PRIVATE_MESSAGE);

    verifyNoInteractions(tray);
  }

  @Test
  void ourOwnPrivateTextDoesNotNotifyUs() {
    privateText(true, "hello", InterceptorEventType.PRIVATE_MESSAGE);

    verify(notifications, never()).notifyIrcEvent(any(), any(), any(), any(), any(), any());
    verifyNoInteractions(tray);
  }

  @Test
  void aFailingTrayDoesNotInterruptInboundHandling() {
    doThrow(new IllegalStateException("no tray"))
        .when(tray)
        .notifyPrivateMessage(any(), any(), any());
    doThrow(new IllegalStateException("no tray"))
        .when(tray)
        .notifyHighlight(any(), any(), any(), any());

    assertDoesNotThrow(() -> privateText(false, "hi", InterceptorEventType.PRIVATE_MESSAGE));
    assertDoesNotThrow(() -> channelText(OTHER, "hi me", InterceptorEventType.MESSAGE, null, true));
  }

  @Test
  void noticesNotifyOnlyWhenAsked() {
    alerts.onNotice("libera", "", "alice", "heads up", false, "m1");

    verifyIntercepted("status", "heads up", InterceptorEventType.NOTICE);
    verify(notifications, never()).notifyIrcEvent(any(), any(), any(), any(), any(), any());

    alerts.onNotice("libera", "#ircafe", "alice", "heads up", true, "m1");

    verifyIntercepted("#ircafe", "heads up", InterceptorEventType.NOTICE);
    verify(notifications)
        .notifyIrcEvent(
            EventType.NOTICE_RECEIVED,
            "libera",
            "#ircafe",
            "alice",
            "Notice from alice",
            "heads up");
  }

  private void channelText(
      TargetRef active,
      String text,
      InterceptorEventType type,
      NotificationRuleMatch match,
      boolean mention) {
    alerts.onChannelText(
        "libera",
        "#ircafe",
        active,
        "alice",
        text,
        type,
        new PreparedChannelText(match, mention, Decision.ALLOW),
        "m1");
  }

  private void privateText(boolean fromSelf, String text, InterceptorEventType type) {
    alerts.onPrivateText("libera", "alice", fromSelf, "alice", text, type, "m1");
  }

  private static NotificationRuleMatch match(int start, int end) {
    return new NotificationRuleMatch("greeting", "", start, end, null);
  }

  private void verifyIntercepted(String target, String text, InterceptorEventType type) {
    verify(notifications).recordInterceptorEvent("libera", target, "alice", null, text, type, "m1");
  }

  private void verifyNotified(EventType type, String title, String body) {
    verify(notifications).notifyIrcEvent(type, "libera", null, "alice", title, body);
  }
}

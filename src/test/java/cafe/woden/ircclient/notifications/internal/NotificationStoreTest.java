package cafe.woden.ircclient.notifications.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.UiSettingsPort;
import cafe.woden.ircclient.app.api.UiSettingsSnapshotTestFixtures;
import cafe.woden.ircclient.model.TargetRef;
import java.util.List;
import org.junit.jupiter.api.Test;

class NotificationStoreTest {

  @Test
  void recordsEventsAcrossCategoriesAndCountsPerServer() {
    NotificationStore store = new NotificationStore();
    TargetRef chan = new TargetRef("libera", "#ircafe");

    store.recordHighlight(chan, "alice", "alice: ping", "msg-highlight");
    store.recordRuleMatch(chan, "bob", "Rule A", "match snippet", "msg-rule");
    store.recordIrcEvent(
        "libera", "#ircafe", "carol", "Topic changed", "new topic body", "msg-irc");

    assertEquals(1, store.listAll("libera").size());
    assertEquals("alice: ping", store.listAll("libera").getFirst().snippet());
    assertEquals("msg-highlight", store.listAll("libera").getFirst().messageId());
    assertEquals(1, store.listAllRuleMatches("libera").size());
    assertEquals("msg-rule", store.listAllRuleMatches("libera").getFirst().messageId());
    assertEquals(1, store.listAllIrcEventRules("libera").size());
    assertEquals("msg-irc", store.listAllIrcEventRules("libera").getFirst().messageId());
    assertEquals(3, store.count("libera"));
  }

  @Test
  void ignoresUiOnlyAndNonChannelTargets() {
    NotificationStore store = new NotificationStore();

    store.recordHighlight(TargetRef.notifications("libera"), "alice");
    store.recordHighlight(new TargetRef("libera", "status"), "alice");
    store.recordRuleMatch(TargetRef.dccTransfers("libera"), "alice", "Rule A", "snippet");
    store.recordRuleMatch(new TargetRef("libera", "status"), "alice", "Rule A", "snippet");

    assertEquals(0, store.count("libera"));
    assertTrue(store.listAll("libera").isEmpty());
    assertTrue(store.listAllRuleMatches("libera").isEmpty());
  }

  @Test
  void boundedHighlightBucketsUseFeaturePolicySafetyFloor() {
    NotificationStore store = new NotificationStore(2);
    TargetRef chan = new TargetRef("libera", "#ircafe");

    for (int i = 0; i < 55; i++) {
      store.recordHighlight(chan, "alice", "message-" + i, "msg-" + i);
    }

    assertEquals(50, store.listAll("libera").size());
    assertEquals("message-5", store.listAll("libera").getFirst().snippet());
    assertEquals("message-54", store.listRecent("libera", 1).getFirst().snippet());
  }

  @Test
  void defaultRuleMatchCooldownSuppressesDuplicatesUntilChannelCleared() {
    NotificationStore store = new NotificationStore();
    TargetRef chan = new TargetRef("libera", "#ircafe");

    store.recordRuleMatch(chan, "alice", "Rule A", "first");
    store.recordRuleMatch(chan, "alice", "Rule A", "second");

    assertEquals(1, store.listAllRuleMatches("libera").size());

    store.clearChannel(chan);
    assertEquals(0, store.listAllRuleMatches("libera").size());

    store.recordRuleMatch(chan, "alice", "Rule A", "third");
    assertEquals(1, store.listAllRuleMatches("libera").size());
  }

  @Test
  void cooldownCanBeDisabledViaUiSettingsPort() {
    UiSettingsPort settings = mock(UiSettingsPort.class);
    when(settings.get())
        .thenReturn(
            UiSettingsSnapshotTestFixtures.builder().notificationRuleCooldownSeconds(0).build());

    NotificationStore store = new NotificationStore(settings, 2000);
    TargetRef chan = new TargetRef("libera", "#ircafe");

    store.recordRuleMatch(chan, "alice", "Rule A", "first");
    store.recordRuleMatch(chan, "alice", "Rule A", "second");

    assertEquals(2, store.listAllRuleMatches("libera").size());
  }

  @Test
  void clearSelectedRemovesOnlyChosenRowsAndClearsRuleCooldownForRemovedRule() {
    NotificationStore store = new NotificationStore();
    TargetRef chan = new TargetRef("libera", "#ircafe");

    store.recordHighlight(chan, "alice", "alice: ping", "msg-highlight");
    store.recordRuleMatch(chan, "bob", "Rule A", "match snippet", "msg-rule");
    store.recordIrcEvent(
        "libera", "#ircafe", "carol", "Topic changed", "new topic body", "msg-irc");

    var ruleEvent = store.listAllRuleMatches("libera").getFirst();
    var ircEvent = store.listAllIrcEventRules("libera").getFirst();

    assertEquals(2, store.clearSelected("libera", List.of(ruleEvent, ircEvent)));
    assertEquals(1, store.listAll("libera").size());
    assertTrue(store.listAllRuleMatches("libera").isEmpty());
    assertTrue(store.listAllIrcEventRules("libera").isEmpty());

    store.recordRuleMatch(chan, "bob", "Rule A", "match after clear", "msg-rule-2");
    assertEquals(1, store.listAllRuleMatches("libera").size());
    assertEquals("msg-rule-2", store.listAllRuleMatches("libera").getFirst().messageId());
  }

  @Test
  void storeOperationsUseFeaturePreflightNormalization() {
    NotificationStore store = new NotificationStore();
    TargetRef chan = new TargetRef("libera", "#ircafe");

    store.recordHighlight(chan, "alice", "alice: ping", "msg-highlight");
    store.recordRuleMatch(chan, "bob", "Rule A", "match snippet", "msg-rule");
    store.recordIrcEvent(
        "libera", "#ircafe", "carol", "Topic changed", "new topic body", "msg-irc");

    assertEquals(3, store.count(" libera "));
    assertEquals(1, store.listRecent(" libera ", 1).size());
    assertTrue(store.listRecent("libera", 0).isEmpty());

    store.clearServer(" libera ");

    assertEquals(0, store.count("libera"));
    assertTrue(store.listAll("libera").isEmpty());
    assertTrue(store.listAllRuleMatches("libera").isEmpty());
    assertTrue(store.listAllIrcEventRules("libera").isEmpty());
  }
}

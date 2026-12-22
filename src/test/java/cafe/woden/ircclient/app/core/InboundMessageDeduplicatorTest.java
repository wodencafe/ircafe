package cafe.woden.ircclient.app.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.irc.ircv3.Ircv3MessageIdPort;
import cafe.woden.ircclient.irc.ircv3.Ircv3MessageMutationPort;
import cafe.woden.ircclient.model.TargetRef;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

class InboundMessageDeduplicatorTest {

  private static final TargetRef CHANNEL = new TargetRef("libera", "#ircafe");

  private final Ircv3MessageIdPort messageIds = mock(Ircv3MessageIdPort.class);
  private final Ircv3MessageMutationPort mutations = mock(Ircv3MessageMutationPort.class);
  private final List<Object> published = new ArrayList<>();

  @BeforeEach
  void useTheGivenIdWhenTagsCarryNone() {
    when(messageIds.resolve(any(), any())).thenAnswer(inv -> inv.getArgument(1));
  }

  @Test
  void aRepeatedIdIsADuplicateOnlyForTheSameTargetAndEventType() {
    InboundMessageDeduplicator dedup = deduplicator(published::add);

    assertFalse(dedup.isDuplicate("libera", CHANNEL, "channel-message", "m1", Map.of()));
    assertTrue(dedup.isDuplicate("Libera", CHANNEL, "channel-message", "m1", Map.of()));
    assertFalse(dedup.isDuplicate("libera", CHANNEL, "channel-action", "m1", Map.of()));
    assertFalse(
        dedup.isDuplicate(
            "libera", new TargetRef("libera", "#other"), "channel-message", "m1", Map.of()));
  }

  @Test
  void messagesWithoutAnIdAreNeverDuplicates() {
    InboundMessageDeduplicator dedup = deduplicator(published::add);

    assertFalse(dedup.isDuplicate("libera", CHANNEL, "channel-message", "", Map.of()));
    assertFalse(dedup.isDuplicate("libera", CHANNEL, "channel-message", "", Map.of()));
  }

  @Test
  void mutationsOfAnEarlierMessageAreNeverDuplicates() {
    when(mutations.hasNonReplyMutationTag(any())).thenReturn(true);
    InboundMessageDeduplicator dedup = deduplicator(published::add);

    assertFalse(dedup.isDuplicate("libera", CHANNEL, "channel-message", "m1", Map.of()));
    assertFalse(dedup.isDuplicate("libera", CHANNEL, "channel-message", "m1", Map.of()));
  }

  @Test
  void aBurstOfDuplicatesPublishesOneDiagnosticsEvent() {
    InboundMessageDeduplicator dedup = deduplicator(published::add);

    for (int i = 0; i < 60; i++) {
      dedup.isDuplicate("libera", CHANNEL, "channel-message", "m1", Map.of());
    }

    assertEquals(
        List.of(
            new IrcMediator.InboundMessageDedupDiagnostics(
                "libera", "#ircafe", "channel-message", 1, 1, "m1")),
        published);
  }

  @Test
  void aFailingDiagnosticsListenerDoesNotLetTheDuplicateThrough() {
    ApplicationEventPublisher failing = mock(ApplicationEventPublisher.class);
    doThrow(new IllegalStateException("listener failed")).when(failing).publishEvent(any());
    InboundMessageDeduplicator dedup = deduplicator(failing);

    dedup.isDuplicate("libera", CHANNEL, "channel-message", "m1", Map.of());
    assertTrue(dedup.isDuplicate("libera", CHANNEL, "channel-message", "m1", Map.of()));
  }

  private InboundMessageDeduplicator deduplicator(ApplicationEventPublisher events) {
    return new InboundMessageDeduplicator(messageIds, mutations, events);
  }
}

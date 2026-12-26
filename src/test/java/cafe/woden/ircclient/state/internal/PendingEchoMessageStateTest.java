package cafe.woden.ircclient.state.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cafe.woden.ircclient.model.TargetRef;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class PendingEchoMessageStateTest {

  private final PendingEchoMessageState state = new PendingEchoMessageState();

  @Test
  void consumeByTargetAndTextRemovesMatchingEntry() {
    TargetRef chan = new TargetRef("libera", "#ircafe");
    var pending = state.register(chan, "me", "hello", Instant.parse("2026-02-16T00:00:00Z"));

    var consumed = state.consumeByTargetAndText(chan, "me", "hello");
    assertTrue(consumed.isPresent());
    assertEquals(pending.pendingId(), consumed.get().pendingId());
    assertTrue(state.consumeByTargetAndText(chan, "me", "hello").isEmpty());
  }

  @Test
  void consumePrivateFallbackFindsPrivateTargetOnSameServer() {
    TargetRef chan = new TargetRef("libera", "#ircafe");
    TargetRef pm = new TargetRef("libera", "friend");
    state.register(chan, "me", "hello", Instant.parse("2026-02-16T00:00:00Z"));
    var pendingPm = state.register(pm, "me", "hello", Instant.parse("2026-02-16T00:00:01Z"));

    var consumed = state.consumePrivateFallback("libera", "me", "hello");
    assertTrue(consumed.isPresent());
    assertEquals(pendingPm.pendingId(), consumed.get().pendingId());
    assertFalse(consumed.get().target().isChannel());
  }

  @Test
  void drainServerReturnsAndRemovesAllEntriesForServer() {
    TargetRef a = new TargetRef("libera", "#a");
    TargetRef b = new TargetRef("oftc", "#b");
    state.register(a, "me", "one", Instant.parse("2026-02-16T00:00:00Z"));
    state.register(b, "me", "two", Instant.parse("2026-02-16T00:00:01Z"));

    var drained = state.drainServer("libera");
    assertEquals(1, drained.size());
    assertEquals("#a", drained.get(0).target().target());
    assertTrue(state.consumeByTargetAndText(a, "me", "one").isEmpty());
    assertTrue(state.consumeByTargetAndText(b, "me", "two").isPresent());
  }

  @Test
  void consumeOldestByTargetRemovesOldestMatchingEntry() {
    TargetRef pm = new TargetRef("libera", "Friend");
    state.register(pm, "me", "one", Instant.parse("2026-02-16T00:00:00Z"));
    var second = state.register(pm, "me", "two", Instant.parse("2026-02-16T00:00:01Z"));

    var consumed = state.consumeOldestByTarget(new TargetRef("libera", "friend"));
    assertTrue(consumed.isPresent());
    assertEquals("one", consumed.get().text());

    var next = state.consumeOldestByTarget(pm);
    assertTrue(next.isPresent());
    assertEquals(second.pendingId(), next.get().pendingId());
  }

  @Test
  void identicalChatAndActionTextReconcileIndependently() {
    TargetRef target = new TargetRef("libera", "#ircafe");
    var action = state.registerAction(target, "me", "waves", Instant.now());
    var chat = state.register(target, "me", "waves", Instant.now());

    assertEquals(chat, state.consumeByTargetAndText(target, "me", "waves").orElseThrow());
    assertEquals(action, state.consumeActionByTargetAndText(target, "me", "waves").orElseThrow());
    assertTrue(state.consumeActionByTargetAndText(target, "me", "waves").isEmpty());
  }

  @Test
  void privateActionFallbackDoesNotConsumeMatchingChat() {
    TargetRef target = new TargetRef("libera", "friend");
    var chat = state.register(target, "me", "waves", Instant.now());
    var action = state.registerAction(target, "me", "waves", Instant.now());

    assertEquals(action, state.consumePrivateActionFallback("libera", "me", "waves").orElseThrow());
    assertEquals(chat, state.consumePrivateFallback("libera", "me", "waves").orElseThrow());
  }

  @Test
  void actionsParticipateInTimeoutAndDisconnectCleanup() {
    TargetRef target = new TargetRef("libera", "#ircafe");
    Instant now = Instant.now();
    var expired = state.registerAction(target, "me", "waves", now.minusSeconds(60));
    var fresh = state.registerAction(target, "me", "smiles", now);
    assertEquals(List.of(expired), state.collectTimedOut(Duration.ofSeconds(45), 10, now));
    assertEquals(List.of(fresh), state.drainServer("libera"));
    assertTrue(state.drainServer("libera").isEmpty());
  }
}

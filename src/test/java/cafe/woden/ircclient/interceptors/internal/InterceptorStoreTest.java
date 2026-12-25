package cafe.woden.ircclient.interceptors.internal;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cafe.woden.ircclient.app.api.InterceptorEventType;
import cafe.woden.ircclient.interceptors.api.InterceptorHit;
import cafe.woden.ircclient.model.InterceptorDefinition;
import cafe.woden.ircclient.model.InterceptorRule;
import cafe.woden.ircclient.model.InterceptorRuleMode;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class InterceptorStoreTest {

  @Test
  void createInterceptorDefaultsToIncludeAllAndExcludeNone() {
    InterceptorStore store = new InterceptorStore(200);
    try {
      InterceptorDefinition def = store.createInterceptor("srv", "Watcher");
      assertEquals(InterceptorRuleMode.ALL, def.channelIncludeMode());
      assertEquals("", def.channelIncludes());
      assertEquals(InterceptorRuleMode.NONE, def.channelExcludeMode());
      assertEquals("", def.channelExcludes());
      assertEquals(InterceptorRuleMode.ALL, def.rules().getFirst().nickMode());
      assertEquals("", def.rules().getFirst().nickPattern());
      assertEquals(InterceptorRuleMode.ALL, def.rules().getFirst().hostmaskMode());
      assertEquals("", def.rules().getFirst().hostmaskPattern());
    } finally {
      store.shutdown();
    }
  }

  @Test
  void capturesMatchingEventsWithRuleDimensions() throws Exception {
    InterceptorStore store = new InterceptorStore(200);
    try {
      InterceptorDefinition def = store.createInterceptor("srv", "Bad words");
      InterceptorDefinition updated =
          new InterceptorDefinition(
              def.id(),
              def.name(),
              true,
              "srv",
              InterceptorRuleMode.GLOB,
              "#one,#two",
              InterceptorRuleMode.GLOB,
              "#two-ops",
              false,
              false,
              false,
              "NOTIF_1",
              false,
              "",
              false,
              "",
              "",
              "",
              List.of(
                  new InterceptorRule(
                      true,
                      "Swear words",
                      "message,action",
                      InterceptorRuleMode.REGEX,
                      "(damn|heck)",
                      InterceptorRuleMode.LIKE,
                      "ali",
                      InterceptorRuleMode.GLOB,
                      "*!ident@host.example")));
      store.saveInterceptor("srv", updated);

      store.ingestEvent(
          "srv",
          "#one",
          "alice",
          "alice!ident@host.example",
          "this is heck",
          InterceptorEventType.MESSAGE);
      store.ingestEvent(
          "srv",
          "#three",
          "alice",
          "alice!ident@host.example",
          "this is heck",
          InterceptorEventType.MESSAGE);
      store.ingestEvent(
          "srv",
          "#one",
          "alice",
          "alice!other@host.example",
          "this is heck",
          InterceptorEventType.MESSAGE);
      store.ingestEvent(
          "srv",
          "#one",
          "alice",
          "alice!ident@host.example",
          "this is heck",
          InterceptorEventType.NOTICE);

      List<InterceptorHit> hits = waitForHits(store, "srv", def.id(), 1);
      assertEquals(1, hits.size());
      assertEquals("#one", hits.getFirst().channel());
      assertEquals("alice", hits.getFirst().fromNick());
      assertEquals("Swear words", hits.getFirst().reason());
      assertEquals("message", hits.getFirst().eventType());
      assertEquals("alice!ident@host.example", hits.getFirst().fromHostmask());
    } finally {
      store.shutdown();
    }
  }

  @Test
  void storesMessageIdsAndCanClearSelectedHitsOnly() throws Exception {
    InterceptorStore store = new InterceptorStore(200);
    try {
      InterceptorDefinition def = store.createInterceptor("srv", "Watcher");
      InterceptorDefinition updated =
          new InterceptorDefinition(
              def.id(),
              def.name(),
              true,
              "srv",
              InterceptorRuleMode.ALL,
              "",
              InterceptorRuleMode.NONE,
              "",
              false,
              false,
              false,
              "NOTIF_1",
              false,
              "",
              false,
              "",
              "",
              "",
              List.of(
                  new InterceptorRule(
                      true,
                      "Everything",
                      "message",
                      InterceptorRuleMode.LIKE,
                      "line",
                      InterceptorRuleMode.ALL,
                      "",
                      InterceptorRuleMode.ALL,
                      "")));
      store.saveInterceptor("srv", updated);

      store.ingestEvent(
          "srv",
          "#ircafe",
          "alice",
          "alice!ident@host.example",
          "first line",
          InterceptorEventType.MESSAGE,
          "msg-1");
      store.ingestEvent(
          "srv",
          "#ircafe",
          "alice",
          "alice!ident@host.example",
          "second line",
          InterceptorEventType.MESSAGE,
          "msg-2");

      List<InterceptorHit> hits = waitForHits(store, "srv", def.id(), 2);
      assertEquals(
          List.of("msg-1", "msg-2"), hits.stream().map(InterceptorHit::messageId).toList());
      assertEquals(2, store.hitCount("srv", def.id()));

      int removed = store.clearHits("srv", def.id(), List.of(hits.getFirst()));
      assertEquals(1, removed);

      List<InterceptorHit> remaining = waitForHits(store, "srv", def.id(), 1);
      assertEquals(1, remaining.size());
      assertEquals("msg-2", remaining.getFirst().messageId());
      assertEquals("second line", remaining.getFirst().message());
      assertEquals(1, store.hitCount("srv", def.id()));
    } finally {
      store.shutdown();
    }
  }

  @Test
  void anyServerScopeMatchesOtherServers() throws Exception {
    InterceptorStore store = new InterceptorStore(200);
    try {
      InterceptorDefinition def = store.createInterceptor("owner", "Global watcher");
      InterceptorDefinition updated =
          new InterceptorDefinition(
              def.id(),
              def.name(),
              true,
              "",
              InterceptorRuleMode.GLOB,
              "#*",
              InterceptorRuleMode.GLOB,
              "",
              false,
              false,
              false,
              "NOTIF_1",
              false,
              "",
              false,
              "",
              "",
              "",
              List.of(
                  new InterceptorRule(
                      true,
                      "Join watcher",
                      "join",
                      InterceptorRuleMode.LIKE,
                      "joined",
                      InterceptorRuleMode.GLOB,
                      "bad*",
                      InterceptorRuleMode.GLOB,
                      "*!*@*")));
      store.saveInterceptor("owner", updated);

      store.ingestEvent(
          "other", "#chan", "badguy", "badguy!id@host", "joined #chan", InterceptorEventType.JOIN);

      List<InterceptorHit> hits = waitForHits(store, "owner", def.id(), 1);
      assertEquals(1, hits.size());
      assertEquals("other", hits.getFirst().serverId());
      assertEquals("join", hits.getFirst().eventType());
    } finally {
      store.shutdown();
    }
  }

  @Test
  void networkScopedInterceptorMatchesOnlyItsQualifiedNetwork() throws Exception {
    InterceptorStore store = new InterceptorStore(200);
    String scopeServerId = "quassel{net:libera}";
    try {
      InterceptorDefinition def = store.createInterceptor(scopeServerId, "Libera watcher");
      InterceptorDefinition updated =
          new InterceptorDefinition(
              def.id(),
              def.name(),
              true,
              scopeServerId,
              InterceptorRuleMode.GLOB,
              "#*",
              InterceptorRuleMode.GLOB,
              "",
              false,
              false,
              false,
              "NOTIF_1",
              false,
              "",
              false,
              "",
              "",
              "",
              List.of(
                  new InterceptorRule(
                      true,
                      "Match",
                      "message",
                      InterceptorRuleMode.LIKE,
                      "ping",
                      InterceptorRuleMode.GLOB,
                      "",
                      InterceptorRuleMode.GLOB,
                      "")));
      store.saveInterceptor(scopeServerId, updated);

      store.ingestEvent(
          "quassel",
          "#ircafe{net:libera}",
          "alice",
          "alice!ident@host.example",
          "ping",
          InterceptorEventType.MESSAGE);
      store.ingestEvent(
          "quassel",
          "#ircafe{net:oftc}",
          "alice",
          "alice!ident@host.example",
          "ping",
          InterceptorEventType.MESSAGE);

      List<InterceptorHit> hits = waitForHits(store, scopeServerId, def.id(), 1);
      assertEquals(1, hits.size());
      assertEquals("#ircafe{net:libera}", hits.getFirst().channel());
    } finally {
      store.shutdown();
    }
  }

  @Test
  void serverScopedInterceptorStillMatchesQualifiedNetworkChannels() throws Exception {
    InterceptorStore store = new InterceptorStore(200);
    try {
      InterceptorDefinition def = store.createInterceptor("quassel", "Server watcher");
      InterceptorDefinition updated =
          new InterceptorDefinition(
              def.id(),
              def.name(),
              true,
              "quassel",
              InterceptorRuleMode.GLOB,
              "#*",
              InterceptorRuleMode.GLOB,
              "",
              false,
              false,
              false,
              "NOTIF_1",
              false,
              "",
              false,
              "",
              "",
              "",
              List.of(
                  new InterceptorRule(
                      true,
                      "Match",
                      "message",
                      InterceptorRuleMode.LIKE,
                      "ping",
                      InterceptorRuleMode.GLOB,
                      "",
                      InterceptorRuleMode.GLOB,
                      "")));
      store.saveInterceptor("quassel", updated);

      store.ingestEvent(
          "quassel",
          "#ircafe{net:libera}",
          "alice",
          "alice!ident@host.example",
          "ping",
          InterceptorEventType.MESSAGE);

      List<InterceptorHit> hits = waitForHits(store, "quassel", def.id(), 1);
      assertEquals(1, hits.size());
      assertEquals("#ircafe{net:libera}", hits.getFirst().channel());
    } finally {
      store.shutdown();
    }
  }

  @Test
  void createsUniqueNamesPerServer() {
    InterceptorStore store = new InterceptorStore(200);
    try {
      InterceptorDefinition a = store.createInterceptor("srv", "Watcher");
      InterceptorDefinition b = store.createInterceptor("srv", "Watcher");
      assertTrue(b.name().startsWith("Watcher"));
      assertTrue(!a.id().equals(b.id()));
    } finally {
      store.shutdown();
    }
  }

  @Test
  void listInterceptorRefsForBaseServerIncludesScopedAndUnscopedKeys() {
    InterceptorStore store = new InterceptorStore(200);
    try {
      InterceptorDefinition root = store.createInterceptor("quassel", "Root watcher");
      InterceptorDefinition libera =
          store.createInterceptor("quassel{net:libera}", "Libera watcher");
      store.createInterceptor("quassel{net:oftc}", "OFTC watcher");
      store.createInterceptor("libera", "Other backend");

      List<InterceptorStore.ScopedInterceptorRef> refs =
          store.listInterceptorRefsForBaseServer("quassel");
      Set<String> keys =
          refs.stream()
              .map(ref -> ref.serverId() + "/" + ref.interceptorId())
              .collect(java.util.stream.Collectors.toSet());

      assertTrue(keys.contains("quassel/" + root.id()));
      assertTrue(keys.contains("quassel{net:libera}/" + libera.id()));
      assertTrue(keys.stream().noneMatch(key -> key.startsWith("libera/")));
    } finally {
      store.shutdown();
    }
  }

  @Test
  void clearServerHitsKeepsDefinitions() {
    InterceptorStore store = new InterceptorStore(200);
    try {
      InterceptorDefinition def = store.createInterceptor("srv", "Watcher");
      store.clearServerHits("srv");

      List<InterceptorDefinition> defs = store.listInterceptors("srv");
      assertEquals(1, defs.size());
      assertEquals(def.id(), defs.getFirst().id());
    } finally {
      store.shutdown();
    }
  }

  @Test
  void ingestEventAfterShutdownIsIgnored() {
    InterceptorStore store = new InterceptorStore(200);
    InterceptorDefinition def = store.createInterceptor("srv", "Watcher");
    store.shutdown();

    assertDoesNotThrow(
        () ->
            store.ingestEvent(
                "srv",
                "#ircafe",
                "alice",
                "alice!ident@host.example",
                "late event",
                InterceptorEventType.MESSAGE,
                "msg-late"));
    assertEquals(0, store.hitCount("srv", def.id()));
  }

  @Test
  void setInterceptorEnabledTogglesState() {
    InterceptorStore store = new InterceptorStore(200);
    try {
      InterceptorDefinition def = store.createInterceptor("srv", "Watcher");
      assertTrue(store.interceptor("srv", def.id()).enabled());

      assertTrue(store.setInterceptorEnabled("srv", def.id(), false));
      assertFalse(store.interceptor("srv", def.id()).enabled());
      assertFalse(store.setInterceptorEnabled("srv", def.id(), false));

      assertTrue(store.setInterceptorEnabled("srv", def.id(), true));
      assertTrue(store.interceptor("srv", def.id()).enabled());
    } finally {
      store.shutdown();
    }
  }

  @Test
  void channelFilterModesAllAndNoneOverridePatternText() throws Exception {
    InterceptorStore store = new InterceptorStore(200);
    try {
      InterceptorDefinition def = store.createInterceptor("srv", "Mode test");
      InterceptorRule rule =
          new InterceptorRule(
              true,
              "Any ping",
              "message",
              InterceptorRuleMode.LIKE,
              "ping",
              InterceptorRuleMode.LIKE,
              "",
              InterceptorRuleMode.GLOB,
              "");

      store.saveInterceptor(
          "srv",
          new InterceptorDefinition(
              def.id(),
              def.name(),
              true,
              "srv",
              InterceptorRuleMode.ALL,
              "#never-match-this",
              InterceptorRuleMode.NONE,
              "#also-ignored",
              false,
              false,
              false,
              "NOTIF_1",
              false,
              "",
              false,
              "",
              "",
              "",
              List.of(rule)));

      store.ingestEvent(
          "srv", "#general", "alice", "alice!id@host", "ping", InterceptorEventType.MESSAGE);
      assertEquals(1, waitForHits(store, "srv", def.id(), 1).size());

      store.clearHits("srv", def.id());

      store.saveInterceptor(
          "srv",
          new InterceptorDefinition(
              def.id(),
              def.name(),
              true,
              "srv",
              InterceptorRuleMode.NONE,
              "#general",
              InterceptorRuleMode.NONE,
              "",
              false,
              false,
              false,
              "NOTIF_1",
              false,
              "",
              false,
              "",
              "",
              "",
              List.of(rule)));

      store.ingestEvent(
          "srv", "#general", "alice", "alice!id@host", "ping", InterceptorEventType.MESSAGE);
      assertEquals(0, waitForHits(store, "srv", def.id(), 1).size());

      store.clearHits("srv", def.id());

      store.saveInterceptor(
          "srv",
          new InterceptorDefinition(
              def.id(),
              def.name(),
              true,
              "srv",
              InterceptorRuleMode.ALL,
              "",
              InterceptorRuleMode.ALL,
              "",
              false,
              false,
              false,
              "NOTIF_1",
              false,
              "",
              false,
              "",
              "",
              "",
              List.of(rule)));

      store.ingestEvent(
          "srv", "#general", "alice", "alice!id@host", "ping", InterceptorEventType.MESSAGE);
      assertEquals(0, waitForHits(store, "srv", def.id(), 1).size());
    } finally {
      store.shutdown();
    }
  }

  private static List<InterceptorHit> waitForHits(
      InterceptorStore store, String ownerServerId, String interceptorId, int atLeast)
      throws Exception {
    for (int i = 0; i < 30; i++) {
      List<InterceptorHit> hits = store.listHits(ownerServerId, interceptorId, 100);
      if (hits.size() >= atLeast) {
        return hits;
      }
      Thread.sleep(40L);
    }
    return store.listHits(ownerServerId, interceptorId, 100);
  }
}

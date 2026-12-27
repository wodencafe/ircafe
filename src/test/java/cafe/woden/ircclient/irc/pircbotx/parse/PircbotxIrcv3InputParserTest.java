package cafe.woden.ircclient.irc.pircbotx.parse;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.irc.ServerIrcEvent;
import cafe.woden.ircclient.irc.ircv3.Ircv3CapabilitySnapshot;
import cafe.woden.ircclient.irc.ircv3.Ircv3InboundCommandSignalRuntimeCatalog;
import cafe.woden.ircclient.irc.ircv3.Ircv3InboundTagSignalRuntimeCatalog;
import cafe.woden.ircclient.irc.ircv3.Ircv3RuntimeCatalogs;
import cafe.woden.ircclient.irc.ircv3.Ircv3RuntimeTestFixtures;
import cafe.woden.ircclient.irc.ircv3.Ircv3StsPolicyService;
import cafe.woden.ircclient.irc.ircv3.spi.Ircv3InboundTagOperation;
import cafe.woden.ircclient.irc.ircv3.spi.Ircv3InboundTagRequest;
import cafe.woden.ircclient.irc.ircv3.spi.Ircv3InboundTagSignal;
import cafe.woden.ircclient.irc.ircv3.spi.Ircv3InboundTagSignalProvider;
import cafe.woden.ircclient.irc.ircv3.spi.Ircv3InboundTagSignalType;
import cafe.woden.ircclient.irc.pircbotx.state.PircbotxConnectionState;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.pircbotx.Channel;
import org.pircbotx.Configuration;
import org.pircbotx.PircBotX;
import org.pircbotx.User;
import org.pircbotx.UserHostmask;
import org.pircbotx.hooks.events.QuitEvent;
import org.pircbotx.hooks.events.ServerResponseEvent;
import org.pircbotx.hooks.events.UserListEvent;
import org.pircbotx.hooks.managers.ListenerManager;
import org.pircbotx.output.OutputCAP;

class PircbotxIrcv3InputParserTest {

  private static final Ircv3RuntimeCatalogs DEFAULT_CATALOGS = Ircv3RuntimeTestFixtures.catalogs();

  @Test
  void capAckUpdatesConnectionStateAndEmitsCapabilityEvent() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    parser.processCommand(
        "*",
        source("server"),
        "CAP",
        ":server CAP me ACK :echo-message typing",
        List.of("me", "ACK", ":echo-message typing"),
        ImmutableMap.of());

    assertTrue(conn.capabilitySnapshot().echoMessageCapAcked());
    assertFalse(conn.capabilitySnapshot().typingAvailable());
    assertTrue(
        out.stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                e ->
                    e instanceof IrcEvent.Ircv3CapabilityChanged cap
                        && "ACK".equalsIgnoreCase(cap.subcommand())
                        && "echo-message".equalsIgnoreCase(cap.capability())
                        && cap.enabled()));
  }

  @Test
  void capLsEmitsCapabilityAvailabilityEvents() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    parser.processCommand(
        "*",
        source("server"),
        "CAP",
        ":server CAP me LS :message-tags typing",
        List.of("me", "LS", ":message-tags typing"),
        ImmutableMap.of());

    assertTrue(
        out.stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                e ->
                    e instanceof IrcEvent.Ircv3CapabilityChanged cap
                        && "LS".equalsIgnoreCase(cap.subcommand())
                        && "message-tags".equalsIgnoreCase(cap.capability())
                        && !cap.enabled()));
  }

  @Test
  void capLsSendsFallbackReqForMessageTagsWhenOfferedButNotEnabled() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircBotX bot = spy(dummyBot());
    OutputCAP outputCap = mock(OutputCAP.class);
    doReturn(outputCap).when(bot).sendCAP();
    PircbotxIrcv3InputParser parser = parser(bot, "libera", conn, out::add, stsPolicies());

    parser.processCommand(
        "*",
        source("server"),
        "CAP",
        ":server CAP me LS :message-tags typing",
        List.of("me", "LS", ":message-tags typing"),
        ImmutableMap.of());

    verify(outputCap, atLeastOnce()).request("message-tags");
  }

  @Test
  void capLsSendsFallbackReqForPublishedDraftHistoryCapability() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircBotX bot = spy(dummyBot());
    OutputCAP outputCap = mock(OutputCAP.class);
    doReturn(outputCap).when(bot).sendCAP();
    PircbotxIrcv3InputParser parser = parser(bot, "libera", conn, out::add, stsPolicies());

    parser.processCommand(
        "*",
        source("server"),
        "CAP",
        ":server CAP me LS :batch draft/chathistory",
        List.of("me", "LS", ":batch draft/chathistory"),
        ImmutableMap.of());

    verify(outputCap, atLeastOnce()).request("batch", "draft/chathistory");
  }

  @Test
  void capNakEmitsCapabilityChangedDisabledEvent() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    parser.processCommand(
        "*",
        source("server"),
        "CAP",
        ":server CAP me NAK :message-tags",
        List.of("me", "NAK", ":message-tags"),
        ImmutableMap.of());

    assertTrue(
        out.stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                e ->
                    e instanceof IrcEvent.Ircv3CapabilityChanged cap
                        && "NAK".equalsIgnoreCase(cap.subcommand())
                        && "message-tags".equalsIgnoreCase(cap.capability())
                        && !cap.enabled()));
  }

  @Test
  void capAckForDraftTypingEmitsEventWithoutChangingTrackedState() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());
    Ircv3CapabilitySnapshot before = conn.capabilitySnapshot();

    parser.processCommand(
        "*",
        source("server"),
        "CAP",
        ":server CAP me ACK :draft/typing",
        List.of("me", "ACK", ":draft/typing"),
        ImmutableMap.of());

    assertEquals(before, conn.capabilitySnapshot());
    assertTrue(
        out.stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                e ->
                    e instanceof IrcEvent.Ircv3CapabilityChanged cap
                        && "ACK".equalsIgnoreCase(cap.subcommand())
                        && "draft/typing".equalsIgnoreCase(cap.capability())
                        && cap.enabled()));
  }

  @Test
  void capAckTracksStandardRepliesState() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    parser.processCommand(
        "*",
        source("server"),
        "CAP",
        ":server CAP me ACK :standard-replies",
        List.of("me", "ACK", ":standard-replies"),
        ImmutableMap.of());

    assertTrue(conn.capabilitySnapshot().standardRepliesCapAcked());
  }

  @Test
  void capAckTracksMonitorAndExtendedMonitorState() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    parser.processCommand(
        "*",
        source("server"),
        "CAP",
        ":server CAP me ACK :monitor extended-monitor",
        List.of("me", "ACK", ":monitor extended-monitor"),
        ImmutableMap.of());

    assertTrue(conn.capabilitySnapshot().monitorCapAcked());
    assertTrue(conn.capabilitySnapshot().extendedMonitorCapAcked());
  }

  @Test
  void capDelClearsMonitorAndExtendedMonitorState() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    parser.processCommand(
        "*",
        source("server"),
        "CAP",
        ":server CAP me ACK :monitor extended-monitor",
        List.of("me", "ACK", ":monitor extended-monitor"),
        ImmutableMap.of());
    assertTrue(conn.capabilitySnapshot().monitorCapAcked());
    assertTrue(conn.capabilitySnapshot().extendedMonitorCapAcked());

    parser.processCommand(
        "*",
        source("server"),
        "CAP",
        ":server CAP me DEL :monitor extended-monitor",
        List.of("me", "DEL", ":monitor extended-monitor"),
        ImmutableMap.of());

    assertFalse(conn.capabilitySnapshot().monitorCapAcked());
    assertFalse(conn.capabilitySnapshot().extendedMonitorCapAcked());
  }

  @Test
  void capAckTracksDraftExtendedMonitorAlias() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    parser.processCommand(
        "*",
        source("server"),
        "CAP",
        ":server CAP me ACK :draft/extended-monitor",
        List.of("me", "ACK", ":draft/extended-monitor"),
        ImmutableMap.of());

    assertTrue(conn.capabilitySnapshot().extendedMonitorCapAcked());
  }

  @Test
  void capAckTracksMessageEditAndRedactionState() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    parser.processCommand(
        "*",
        source("server"),
        "CAP",
        ":server CAP me ACK :draft/message-edit draft/message-redaction",
        List.of("me", "ACK", ":draft/message-edit draft/message-redaction"),
        ImmutableMap.of());

    assertTrue(conn.capabilitySnapshot().draftMessageEditCapAcked());
    assertTrue(conn.capabilitySnapshot().draftMessageRedactionCapAcked());
  }

  @Test
  void capAckTracksStsAndMultilineState() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    parser.processCommand(
        "*",
        source("server"),
        "CAP",
        ":server CAP me ACK :sts multiline draft/multiline",
        List.of("me", "ACK", ":sts multiline draft/multiline"),
        ImmutableMap.of());

    assertTrue(conn.capabilitySnapshot().stsCapAcked());
    assertTrue(conn.capabilitySnapshot().multilineCapAcked());
    assertTrue(conn.capabilitySnapshot().draftMultilineCapAcked());
  }

  @Test
  void capAckWithMultilineValuesTracksNegotiatedMaxBytes() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    parser.processCommand(
        "*",
        source("server"),
        "CAP",
        ":server CAP me ACK :multiline=max-bytes=4096,max-lines=5,foo=bar draft/multiline=max-bytes=2048,max-lines=3",
        List.of(
            "me",
            "ACK",
            ":multiline=max-bytes=4096,max-lines=5,foo=bar draft/multiline=max-bytes=2048,max-lines=3"),
        ImmutableMap.of());

    assertTrue(conn.capabilitySnapshot().multilineCapAcked());
    assertTrue(conn.capabilitySnapshot().draftMultilineCapAcked());
    assertEquals(4096L, conn.capabilitySnapshot().multilineMaxBytes());
    assertEquals(5L, conn.capabilitySnapshot().multilineMaxLines());
    assertEquals(2048L, conn.capabilitySnapshot().draftMultilineMaxBytes());
    assertEquals(3L, conn.capabilitySnapshot().draftMultilineMaxLines());
  }

  @Test
  void capLsValueIsUsedWhenAckOmitsMultilineValue() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    parser.processCommand(
        "*",
        source("server"),
        "CAP",
        ":server CAP me LS * :multiline=max-bytes=3072,max-lines=4",
        List.of("me", "LS", "*", ":multiline=max-bytes=3072,max-lines=4"),
        ImmutableMap.of());
    parser.processCommand(
        "*",
        source("server"),
        "CAP",
        ":server CAP me ACK :multiline",
        List.of("me", "ACK", ":multiline"),
        ImmutableMap.of());

    assertTrue(conn.capabilitySnapshot().multilineCapAcked());
    assertEquals(3072L, conn.capabilitySnapshot().multilineMaxBytes());
    assertEquals(4L, conn.capabilitySnapshot().multilineMaxLines());
  }

  @Test
  void capDelClearsMultilineMaxBytes() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    parser.processCommand(
        "*",
        source("server"),
        "CAP",
        ":server CAP me ACK :multiline=max-bytes=3072,max-lines=4",
        List.of("me", "ACK", ":multiline=max-bytes=3072,max-lines=4"),
        ImmutableMap.of());
    assertEquals(3072L, conn.capabilitySnapshot().multilineMaxBytes());
    assertEquals(4L, conn.capabilitySnapshot().multilineMaxLines());

    parser.processCommand(
        "*",
        source("server"),
        "CAP",
        ":server CAP me DEL :multiline",
        List.of("me", "DEL", ":multiline"),
        ImmutableMap.of());
    assertEquals(0L, conn.capabilitySnapshot().multilineMaxBytes());
    assertEquals(0L, conn.capabilitySnapshot().multilineMaxLines());
  }

  @Test
  void finalChathistoryCapAlsoUpdatesChatHistoryState() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    parser.processCommand(
        "*",
        source("server"),
        "CAP",
        ":server CAP me ACK :chathistory",
        List.of("me", "ACK", ":chathistory"),
        ImmutableMap.of());

    assertTrue(conn.capabilitySnapshot().chatHistoryCapAcked());
    assertTrue(
        out.stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                e ->
                    e instanceof IrcEvent.Ircv3CapabilityChanged cap
                        && "ACK".equalsIgnoreCase(cap.subcommand())
                        && "chathistory".equalsIgnoreCase(cap.capability())
                        && cap.enabled()));
  }

  @Test
  void capAckWithCapV3ModifiersStillUpdatesHistoryState() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    parser.processCommand(
        "*",
        source("server"),
        "CAP",
        ":server CAP me ACK :~batch =chathistory",
        List.of("me", "ACK", ":~batch =chathistory"),
        ImmutableMap.of());

    assertTrue(conn.capabilitySnapshot().batchCapAcked());
    assertTrue(conn.capabilitySnapshot().chatHistoryCapAcked());
  }

  @Test
  void draftReadMarkerCapAckUpdatesReadMarkerState() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    parser.processCommand(
        "*",
        source("server"),
        "CAP",
        ":server CAP me ACK :draft/read-marker",
        List.of("me", "ACK", ":draft/read-marker"),
        ImmutableMap.of());

    assertTrue(conn.capabilitySnapshot().readMarkerCapAcked());
    assertTrue(
        out.stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                e ->
                    e instanceof IrcEvent.Ircv3CapabilityChanged cap
                        && "ACK".equalsIgnoreCase(cap.subcommand())
                        && "draft/read-marker".equalsIgnoreCase(cap.capability())
                        && cap.enabled()));
  }

  @Test
  void capNewEmitsCapabilityAvailabilityEvent() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    parser.processCommand(
        "*",
        source("server"),
        "CAP",
        ":server CAP me NEW :draft/react",
        List.of("me", "NEW", ":draft/react"),
        ImmutableMap.of());

    assertTrue(
        out.stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                e ->
                    e instanceof IrcEvent.Ircv3CapabilityChanged cap
                        && "NEW".equalsIgnoreCase(cap.subcommand())
                        && "draft/react".equalsIgnoreCase(cap.capability())));
  }

  @Test
  void capAckForTagOnlyNamesLeavesTrackedStateUnchanged() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());
    Ircv3CapabilitySnapshot before = conn.capabilitySnapshot();

    parser.processCommand(
        "*",
        source("server"),
        "CAP",
        ":server CAP me ACK :draft/unreact draft/channel-context",
        List.of("me", "ACK", ":draft/unreact draft/channel-context"),
        ImmutableMap.of());

    assertEquals(before, conn.capabilitySnapshot());
    assertTrue(
        out.stream()
            .map(ServerIrcEvent::event)
            .filter(IrcEvent.Ircv3CapabilityChanged.class::isInstance)
            .map(IrcEvent.Ircv3CapabilityChanged.class::cast)
            .anyMatch(
                cap ->
                    "ACK".equalsIgnoreCase(cap.subcommand())
                        && "draft/unreact".equalsIgnoreCase(cap.capability())
                        && cap.enabled()));
    assertTrue(
        out.stream()
            .map(ServerIrcEvent::event)
            .filter(IrcEvent.Ircv3CapabilityChanged.class::isInstance)
            .map(IrcEvent.Ircv3CapabilityChanged.class::cast)
            .anyMatch(
                cap ->
                    "ACK".equalsIgnoreCase(cap.subcommand())
                        && "draft/channel-context".equalsIgnoreCase(cap.capability())
                        && cap.enabled()));
  }

  @Test
  void capLsLearnsStsPolicyWhenConnectionIsSecure() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    conn.setConnectedEndpoint("irc.example.net", true);
    List<ServerIrcEvent> out = new ArrayList<>();
    Ircv3StsPolicyService stsPolicies = stsPolicies();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies);

    parser.processCommand(
        "*",
        source("server"),
        "CAP",
        ":server CAP me LS * :sts=duration=86400,port=6697,preload",
        List.of("me", "LS", "*", ":sts=duration=86400,port=6697,preload"),
        ImmutableMap.of());

    var policy = stsPolicies.activePolicyForHost("irc.example.net");
    assertTrue(policy.isPresent());
    assertEquals(86400L, policy.get().durationSeconds());
    assertEquals(Integer.valueOf(6697), policy.get().port());
  }

  @Test
  void taggedCommandUsesSelectedServerTimeProviderForEmittedSignals() throws Exception {
    Instant pluginTime = Instant.parse("2026-07-12T20:00:00Z");
    Ircv3InboundTagSignalProvider serverTimeProvider =
        new Ircv3InboundTagSignalProvider() {
          @Override
          public String providerId() {
            return "test-server-time";
          }

          @Override
          public Set<Ircv3InboundTagOperation> inboundTagOperations() {
            return Set.of(Ircv3InboundTagOperation.SERVER_TIME);
          }

          @Override
          public List<Ircv3InboundTagSignal> parse(
              Ircv3InboundTagOperation operation, Ircv3InboundTagRequest request) {
            return List.of(
                Ircv3InboundTagSignal.of(
                    Ircv3InboundTagSignalType.SERVER_TIME, pluginTime.toString()));
          }
        };
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser =
        parser(
            dummyBot(),
            "libera",
            conn,
            out::add,
            stsPolicies(),
            Ircv3InboundTagSignalRuntimeCatalog.fromProviders(List.of(serverTimeProvider)),
            DEFAULT_CATALOGS.inboundCommands());

    parser.processCommand(
        "#ircafe",
        source("alice"),
        "SETNAME",
        "@time=ignored :alice!u@h SETNAME :Alice Liddell",
        List.of(":Alice Liddell"),
        ImmutableMap.of("time", "ignored"));

    IrcEvent.UserSetNameObserved observed =
        out.stream()
            .map(ServerIrcEvent::event)
            .filter(IrcEvent.UserSetNameObserved.class::isInstance)
            .map(IrcEvent.UserSetNameObserved.class::cast)
            .findFirst()
            .orElseThrow();
    assertEquals(pluginTime, observed.at());
  }

  @Test
  void setnameAndChghostAreEmitted() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    UserHostmask alice = source("alice");
    parser.processCommand(
        "#ircafe",
        alice,
        "SETNAME",
        ":alice!u@h SETNAME :Alice Liddell",
        List.of(":Alice Liddell"),
        ImmutableMap.of());

    parser.processCommand(
        "#ircafe",
        alice,
        "CHGHOST",
        ":alice!u@h CHGHOST ~alice gateway/example",
        List.of("~alice", "gateway/example"),
        ImmutableMap.of());

    assertTrue(
        out.stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                e ->
                    e instanceof IrcEvent.UserSetNameObserved sn
                        && "alice".equals(sn.nick())
                        && "Alice Liddell".equals(sn.realName())
                        && sn.source() == IrcEvent.UserSetNameObserved.Source.SETNAME));
    assertTrue(
        out.stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                e ->
                    e instanceof IrcEvent.UserHostChanged ch
                        && "alice".equals(ch.nick())
                        && "~alice".equals(ch.user())
                        && "gateway/example".equals(ch.host())));
    assertTrue(
        out.stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                e ->
                    e instanceof IrcEvent.UserHostmaskObserved hm
                        && "alice".equals(hm.nick())
                        && "alice!~alice@gateway/example".equals(hm.hostmask())));
  }

  @Test
  void extendedJoinEmitsAccountAndRealNameSignals() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircBotX bot = dummyBot();
    bot.getUserChannelDao().createChannel("#ircafe");
    PircbotxIrcv3InputParser parser = parser(bot, "libera", conn, out::add, stsPolicies());

    parser.processCommand(
        "#ircafe",
        source("alice"),
        "JOIN",
        ":alice!u@h JOIN #ircafe alice-account :Alice Liddell",
        List.of("#ircafe", "alice-account", ":Alice Liddell"),
        ImmutableMap.of());

    assertTrue(
        out.stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                e ->
                    e instanceof IrcEvent.UserAccountStateObserved ac
                        && "alice".equals(ac.nick())
                        && IrcEvent.AccountState.LOGGED_IN == ac.accountState()
                        && "alice-account".equals(ac.accountName())));
    assertTrue(
        out.stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                e ->
                    e instanceof IrcEvent.UserSetNameObserved sn
                        && "alice".equals(sn.nick())
                        && "Alice Liddell".equals(sn.realName())
                        && sn.source() == IrcEvent.UserSetNameObserved.Source.EXTENDED_JOIN));
  }

  @Test
  void typingReplyReactAndRedactionTagsAreObservedOnTaggedMessage() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    parser.processCommand(
        "#ircafe",
        source("bob"),
        "TAGMSG",
        "@typing=active;+reply=abc123;+draft/react=:+1;+draft/delete=abc123;+msgid=xyz :bob!u@h TAGMSG #ircafe",
        List.of("#ircafe"),
        ImmutableMap.of(
            "typing", "active",
            "reply", "abc123",
            "draft/react", ":+1",
            "draft/delete", "abc123",
            "msgid", "xyz"));

    assertTrue(
        out.stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                e ->
                    e instanceof IrcEvent.UserTypingObserved t
                        && "bob".equals(t.from())
                        && "#ircafe".equals(t.target())
                        && "active".equals(t.state())));
    assertTrue(
        out.stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                e ->
                    e instanceof IrcEvent.MessageReplyObserved r
                        && "bob".equals(r.from())
                        && "#ircafe".equals(r.target())
                        && "abc123".equals(r.replyToMsgId())));
    assertTrue(
        out.stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                e ->
                    e instanceof IrcEvent.MessageReactObserved r
                        && "bob".equals(r.from())
                        && "#ircafe".equals(r.target())
                        && ":+1".equals(r.reaction())
                        && "abc123".equals(r.messageId())));
    assertTrue(
        out.stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                e ->
                    e instanceof IrcEvent.MessageRedactionObserved r
                        && "bob".equals(r.from())
                        && "#ircafe".equals(r.target())
                        && "abc123".equals(r.messageId())));
  }

  @Test
  void labeledKickAndBanEchoesEmitCompletionObservations() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircBotX bot = dummyBot();
    bot.getUserChannelDao().createChannel("#ircafe");
    PircbotxIrcv3InputParser parser = parser(bot, "libera", conn, out::add, stsPolicies());
    parser.processCommand(
        "#ircafe",
        hostmask("trouble", "u", "h"),
        "JOIN",
        ":trouble!u@h JOIN #ircafe",
        List.of("#ircafe"),
        ImmutableMap.of());

    assertThrows(
        IllegalArgumentException.class,
        () ->
            parser.processCommand(
                "#ircafe",
                source("me"),
                "MODE",
                "@label=ban-1 :me!u@h MODE #ircafe +b trouble!*@*",
                List.of("#ircafe", "+b", "trouble!*@*"),
                ImmutableMap.of("label", "ban-1")));
    parser.processCommand(
        "#ircafe",
        source("me"),
        "KICK",
        "@label=kick-1 :me!u@h KICK #ircafe trouble :test",
        List.of("#ircafe", "trouble", ":test"),
        ImmutableMap.of("label", "kick-1"));

    List<IrcEvent.LabeledResponseObserved> labeled =
        out.stream()
            .map(ServerIrcEvent::event)
            .filter(IrcEvent.LabeledResponseObserved.class::isInstance)
            .map(IrcEvent.LabeledResponseObserved.class::cast)
            .toList();
    assertTrue(
        labeled.stream().anyMatch(e -> "MODE".equals(e.command()) && "ban-1".equals(e.label())));
    assertTrue(
        labeled.stream().anyMatch(e -> "KICK".equals(e.command()) && "kick-1".equals(e.label())));
  }

  @Test
  void labeledNumericEmitsCompletionObservationBeforePircbotxStripsTags() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    parser.handleLine(
        "@time=2026-08-19T19:43:56.130Z;label=invite-1 " + ":irc.example 341 me friend #ircafe");
    assertThrows(
        org.pircbotx.exception.IrcException.class,
        () ->
            parser.handleLine(
                "@time=2026-08-19T19:43:57.130Z;label=mode-1 "
                    + ":irc.example 482 me #ircafe :You're not a channel operator"));

    assertTrue(
        out.stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                e ->
                    e instanceof IrcEvent.LabeledResponseObserved labeled
                        && "341".equals(labeled.command())
                        && "invite-1".equals(labeled.label())
                        && !labeled.failure()));
    assertTrue(
        out.stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                e ->
                    e instanceof IrcEvent.LabeledResponseObserved labeled
                        && "482".equals(labeled.command())
                        && "mode-1".equals(labeled.label())
                        && labeled.failure()));
  }

  @Test
  void unreactTagIgnoresChannelContextOnTagmsg() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    parser.processCommand(
        "me",
        source("bob"),
        "TAGMSG",
        "@+draft/channel-context=#ircafe;+draft/reply=abc123;+draft/unreact=:+1: :bob!u@h TAGMSG me",
        List.of("me"),
        ImmutableMap.of(
            "draft/channel-context", "#ircafe",
            "draft/reply", "abc123",
            "draft/unreact", ":+1:"));

    assertTrue(
        out.stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                e ->
                    e instanceof IrcEvent.MessageUnreactObserved r
                        && "bob".equals(r.from())
                        && "bob".equals(r.target())
                        && ":+1:".equals(r.reaction())
                        && "abc123".equals(r.messageId())));
  }

  @Test
  void selfEchoPrivateMessageStoresFeaturePlannedTargetHint() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    conn.setSelfNickHint("me");
    PircbotxIrcv3InputParser parser =
        parser(dummyBot(), "libera", conn, ignored -> {}, stsPolicies());

    parser.processCommand(
        "alice",
        source("me"),
        "PRIVMSG",
        "@msgid=msg-1 :me!u@h PRIVMSG alice :hello there",
        List.of("alice", ":hello there"),
        ImmutableMap.of("msgid", "msg-1"));

    assertEquals(
        "alice",
        conn.findPrivateTargetHint(
            "me", "PRIVMSG", "hello there", "msg-1", System.currentTimeMillis()));
  }

  @Test
  void selfEchoPrivateMessageUsesRuntimeProviderTargetOverride() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    conn.setSelfNickHint("me");
    Ircv3InboundTagSignalProvider provider =
        new Ircv3InboundTagSignalProvider() {
          @Override
          public String providerId() {
            return "test-echo-target";
          }

          @Override
          public Set<Ircv3InboundTagOperation> inboundTagOperations() {
            return Set.of(Ircv3InboundTagOperation.ECHO_MESSAGE_TARGET_HINT);
          }

          @Override
          public List<Ircv3InboundTagSignal> parse(
              Ircv3InboundTagOperation operation, Ircv3InboundTagRequest request) {
            return List.of(
                new Ircv3InboundTagSignal(
                    Ircv3InboundTagSignalType.ECHO_MESSAGE_TARGET_HINT,
                    "plugin-target",
                    "plugin-msgid"),
                Ircv3InboundTagSignal.of(Ircv3InboundTagSignalType.ECHO_MESSAGE_KIND, "PRIVMSG"),
                Ircv3InboundTagSignal.of(
                    Ircv3InboundTagSignalType.ECHO_MESSAGE_PAYLOAD, "hello there"));
          }
        };
    PircbotxIrcv3InputParser parser =
        parser(
            dummyBot(),
            "libera",
            conn,
            ignored -> {},
            stsPolicies(),
            Ircv3InboundTagSignalRuntimeCatalog.fromProviders(List.of(provider)),
            Ircv3InboundCommandSignalRuntimeCatalog.fromProviders(List.of()));

    parser.processCommand(
        "alice",
        source("me"),
        "PRIVMSG",
        "@msgid=original :me!u@h PRIVMSG alice :hello there",
        List.of("alice", ":hello there"),
        ImmutableMap.of("msgid", "original"));

    assertEquals(
        "plugin-target",
        conn.findPrivateTargetHint(
            "me", "PRIVMSG", "hello there", "plugin-msgid", System.currentTimeMillis()));
  }

  @Test
  void redactCommandEmitsMessageRedactionObserved() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    parser.processCommand(
        "#ircafe",
        source("bob"),
        "REDACT",
        ":bob!u@h REDACT #ircafe abc123 :cleanup",
        List.of("#ircafe", "abc123", ":cleanup"),
        ImmutableMap.of());

    assertTrue(
        out.stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                e ->
                    e instanceof IrcEvent.MessageRedactionObserved r
                        && "bob".equals(r.from())
                        && "#ircafe".equals(r.target())
                        && "abc123".equals(r.messageId())));
  }

  @Test
  void markreadWithoutSourceStillEmitsReadMarker() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    parser.processCommand(
        "#ircafe",
        source("server"),
        "MARKREAD",
        "MARKREAD #ircafe timestamp=2026-02-16T12:30:00.000Z",
        List.of("#ircafe", "timestamp=2026-02-16T12:30:00.000Z"),
        ImmutableMap.of());

    assertTrue(
        out.stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                e ->
                    e instanceof IrcEvent.ReadMarkerObserved rm
                        && "server".equals(rm.from())
                        && "#ircafe".equals(rm.target())
                        && "timestamp=2026-02-16T12:30:00.000Z".equals(rm.marker())));
  }

  @Test
  void standardReplyCommandEmitsStructuredEventWithIdentityMetadata() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    parser.processCommand(
        "*",
        source("server"),
        "FAIL",
        "@label=req-42;msgid=srv-1 :server FAIL CHATHISTORY INVALID_PARAMS timestamp=bad :Invalid selector",
        List.of("CHATHISTORY", "INVALID_PARAMS", "timestamp=bad", ":Invalid selector"),
        ImmutableMap.of("label", "req-42", "msgid", "srv-1"));

    IrcEvent.StandardReply ev =
        out.stream()
            .map(ServerIrcEvent::event)
            .filter(IrcEvent.StandardReply.class::isInstance)
            .map(IrcEvent.StandardReply.class::cast)
            .findFirst()
            .orElse(null);

    assertTrue(ev != null);
    assertEquals(IrcEvent.StandardReplyKind.FAIL, ev.kind());
    assertEquals("CHATHISTORY", ev.command());
    assertEquals("INVALID_PARAMS", ev.code());
    assertEquals("timestamp=bad", ev.context());
    assertEquals("Invalid selector", ev.description());
    assertEquals("srv-1", ev.messageId());
    assertEquals("req-42", ev.ircv3Tags().get("label"));
  }

  @Test
  void rpl324WithMissingModeParamDoesNotThrow() {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    String line = "@time=2026-03-01T22:13:38.124Z :osmium.libera.chat 324 me ##politics +CLTcnrt";
    List<String> parsed = List.of("me", "##politics", "+CLTcnrt");

    assertDoesNotThrow(() -> parser.processServerResponse(324, line, parsed));
  }

  @Test
  void lateNamesRepliesForMissingChannelDoNotThrow() {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircBotX bot = dummyBot();
    PircbotxIrcv3InputParser parser = parser(bot, "libera", conn, out::add, stsPolicies());

    assertDoesNotThrow(
        () ->
            parser.processServerResponse(
                353, ":server 353 me = #ircafe :alice", List.of("me", "=", "#ircafe", ":alice")));
    assertDoesNotThrow(
        () ->
            parser.processServerResponse(
                366,
                ":server 366 me #ircafe :End of /NAMES list.",
                List.of("me", "#ircafe", ":End of /NAMES list.")));
    assertTrue(out.isEmpty());
    assertFalse(bot.getUserChannelDao().containsUser("alice"));
  }

  @Test
  void duplicateNamesReplyForExistingUserHostmaskDoesNotThrow() {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircBotX bot = dummyBot();
    bot.getUserChannelDao().createChannel("#ircafe");
    bot.getUserChannelDao().createUser(hostmask("alice", "~u", "example.test"));
    PircbotxIrcv3InputParser parser = parser(bot, "libera", conn, out::add, stsPolicies());

    assertDoesNotThrow(
        () ->
            parser.processServerResponse(
                353,
                ":server 353 me = #ircafe :@alice!~u@example.test",
                List.of("me", "=", "#ircafe", ":@alice!~u@example.test")));
    assertTrue(out.isEmpty());
    assertEquals(
        Set.of("alice"),
        bot.getUserChannelDao().getChannel("#ircafe").getUsers().stream()
            .map(User::getNick)
            .collect(java.util.stream.Collectors.toSet()));
    assertTrue(
        bot.getUserChannelDao()
            .getChannel("#ircafe")
            .getOps()
            .contains(bot.getUserChannelDao().getUser("alice")));
  }

  @Test
  void overlappingNamesRepliesRetainEveryUserAndPublishCompleteRoster() throws Exception {
    ListenerManager listenerManager = mock(ListenerManager.class);
    PircBotX bot = dummyBot(listenerManager);
    bot.getUserChannelDao().createChannel("#other");
    Channel channel = bot.getUserChannelDao().createChannel("##Llamas");
    PircbotxIrcv3InputParser parser =
        parser(bot, "libera", new PircbotxConnectionState("libera"), e -> {}, stsPolicies());

    parser.handleLine(":server 353 ircafe-test = #other :@Alice!~old@old.test");
    User alice = bot.getUserChannelDao().getUser("Alice");
    String namesLine =
        ":server 353 ircafe-test = ##llamas :first!u@first.test @+alice!~new@new.test +bob!u@bob.test carol";
    parser.handleLine(namesLine);
    parser.handleLine(
        ":server 353 ircafe-test = ##Llamas :dave!u@dave.test @Alice!~new@new.test erin");
    parser.handleLine(":server 366 ircafe-test ##llamas :End of /NAMES list.");

    assertEquals(
        Set.of("first", "Alice", "bob", "carol", "dave", "erin"),
        channel.getUsers().stream()
            .map(User::getNick)
            .collect(java.util.stream.Collectors.toSet()));
    assertSame(alice, bot.getUserChannelDao().getUser("alice"));
    assertTrue(bot.getUserChannelDao().getChannel("#other").getUsers().contains(alice));
    assertTrue(channel.getOps().contains(alice));
    assertTrue(channel.getVoices().contains(alice));
    assertTrue(channel.getVoices().contains(bot.getUserChannelDao().getUser("bob")));
    assertEquals("Alice!~new@new.test", alice.getHostmask());
    assertEquals("bob!u@bob.test", bot.getUserChannelDao().getUser("bob").getHostmask());

    ArgumentCaptor<UserListEvent> rosterEvent = ArgumentCaptor.forClass(UserListEvent.class);
    verify(listenerManager).onEvent(rosterEvent.capture());
    assertEquals(channel.getUsers(), rosterEvent.getValue().getUsers());
    ArgumentCaptor<ServerResponseEvent> response =
        ArgumentCaptor.forClass(ServerResponseEvent.class);
    verify(listenerManager, org.mockito.Mockito.times(4)).onEvent(response.capture());
    assertEquals(namesLine, response.getAllValues().get(1).getRawLine());
  }

  @Test
  void unknownTaggedQuitDoesNotThrowOrInventRosterMembership() throws Exception {
    ListenerManager listenerManager = mock(ListenerManager.class);
    PircBotX bot = dummyBot(listenerManager);
    Channel channel = bot.getUserChannelDao().createChannel("##Llamas");
    PircbotxIrcv3InputParser parser =
        parser(bot, "libera", new PircbotxConnectionState("libera"), e -> {}, stsPolicies());
    parser.handleLine(":server 353 ircafe-test = ##Llamas :alice bob");
    Set<User> before = channel.getUsers();

    assertDoesNotThrow(
        () ->
            parser.handleLine(
                "@time=2026-09-29T20:42:02.289Z :jedi!jedi@user/jedi QUIT :Quit: Back I'll be"));
    assertDoesNotThrow(() -> parser.handleLine(":jedi!jedi@user/jedi QUIT :Already gone"));

    assertEquals(before, channel.getUsers());
    assertFalse(bot.getUserChannelDao().containsUser("jedi"));
    verify(listenerManager, org.mockito.Mockito.never())
        .onEvent(org.mockito.ArgumentMatchers.any(QuitEvent.class));
  }

  @Test
  void knownQuitStillRemovesUserAndPreservesSnapshotAndTags() throws Exception {
    ListenerManager listenerManager = mock(ListenerManager.class);
    PircBotX bot = dummyBot(listenerManager);
    Channel channel = bot.getUserChannelDao().createChannel("##Llamas");
    PircbotxIrcv3InputParser parser =
        parser(bot, "libera", new PircbotxConnectionState("libera"), e -> {}, stsPolicies());
    parser.handleLine(":server 353 ircafe-test = ##Llamas :alice bob");
    parser.handleLine("@time=2026-09-29T20:42:02.289Z :alice!u@host.test QUIT :Client closed");

    assertEquals(
        Set.of("bob"),
        channel.getUsers().stream()
            .map(User::getNick)
            .collect(java.util.stream.Collectors.toSet()));
    assertFalse(bot.getUserChannelDao().containsUser("alice"));
    ArgumentCaptor<QuitEvent> quitEvent = ArgumentCaptor.forClass(QuitEvent.class);
    verify(listenerManager).onEvent(quitEvent.capture());
    QuitEvent event = quitEvent.getValue();
    assertEquals("alice", event.getUser().getNick());
    assertEquals("Client closed", event.getReason());
    assertEquals("2026-09-29T20:42:02.289Z", event.getTags().get("time"));
    assertEquals(1, event.getUserChannelDaoSnapshot().getChannels(event.getUser()).size());
  }

  @Test
  void pongWithServerTimeTagUpdatesPassiveLagSample() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    Instant taggedAt = Instant.now().minusSeconds(10);
    parser.processCommand(
        "*",
        source("server"),
        "PONG",
        "@time=" + taggedAt + " :server PONG server :client",
        List.of("server", ":client"),
        ImmutableMap.of("time", taggedAt.toString()));

    long lagMs = conn.lagMsIfFresh(System.currentTimeMillis());
    assertTrue(lagMs >= 9_000L, "expected lag sample close to server-time delta");
    assertTrue(lagMs <= 30_000L, "lag sample should stay within a sane range");
  }

  @Test
  void pingWithServerTimeTagUpdatesPassiveLagSample() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    Instant taggedAt = Instant.now().minusSeconds(8);
    parser.processCommand(
        "*",
        source("server"),
        "PING",
        "@time=" + taggedAt + " :server PING :client",
        List.of(":client"),
        ImmutableMap.of("time", taggedAt.toString()));

    long lagMs = conn.lagMsIfFresh(System.currentTimeMillis());
    assertTrue(lagMs >= 7_000L, "expected lag sample close to server-time delta");
    assertTrue(lagMs <= 30_000L, "lag sample should stay within a sane range");
  }

  @Test
  void lagProbePongPrioritizesProbeRttOverPassiveServerTimeSample() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    String token = "ircafe-lag-testtoken";
    conn.beginLagProbe(token, System.currentTimeMillis() - 700L);
    Instant taggedAt = Instant.now().minusMillis(10);
    parser.processCommand(
        "*",
        source("server"),
        "PONG",
        "@time=" + taggedAt + " :server PONG server :" + token,
        List.of("server", ":" + token),
        ImmutableMap.of("time", taggedAt.toString()));

    long lagMs = conn.lagMsIfFresh(System.currentTimeMillis());
    assertTrue(lagMs >= 400L, "probe RTT sample should win over passive @time sample");
    assertTrue(lagMs <= 5_000L, "probe RTT should be bounded to a sane test range");
    assertEquals("", conn.currentLagProbeToken());
  }

  @Test
  void numericPongTokenMatchesTransportPingLagProbe() throws Exception {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> out = new ArrayList<>();
    PircbotxIrcv3InputParser parser = parser(dummyBot(), "libera", conn, out::add, stsPolicies());

    conn.beginLagProbe("1742097600", System.currentTimeMillis() - 650L);
    parser.processCommand(
        "*",
        source("server"),
        "PONG",
        ":server PONG server :1742097600",
        List.of("server", ":1742097600"),
        ImmutableMap.of());

    long lagMs = conn.lagMsIfFresh(System.currentTimeMillis());
    assertTrue(lagMs >= 300L, "transport RTT sample should be recorded from numeric PONG tokens");
    assertTrue(lagMs <= 5_000L, "transport RTT should stay within a sane test range");
    assertEquals("", conn.currentLagProbeToken());
  }

  private static Ircv3StsPolicyService stsPolicies() {
    return Ircv3RuntimeTestFixtures.stsPolicyService(DEFAULT_CATALOGS);
  }

  private static PircbotxIrcv3InputParser parser(
      PircBotX bot,
      String serverId,
      PircbotxConnectionState conn,
      Consumer<ServerIrcEvent> sink,
      Ircv3StsPolicyService stsPolicies) {
    return new PircbotxInputParserHookInstaller(stsPolicies, DEFAULT_CATALOGS)
        .createParser(bot, serverId, conn, sink);
  }

  private static PircbotxIrcv3InputParser parser(
      PircBotX bot,
      String serverId,
      PircbotxConnectionState conn,
      Consumer<ServerIrcEvent> sink,
      Ircv3StsPolicyService stsPolicies,
      Ircv3InboundTagSignalRuntimeCatalog inboundTagRuntimeCatalog,
      Ircv3InboundCommandSignalRuntimeCatalog inboundCommandRuntimeCatalog) {
    Ircv3RuntimeCatalogs catalogs =
        new Ircv3RuntimeCatalogs(
            inboundCommandRuntimeCatalog,
            inboundTagRuntimeCatalog,
            DEFAULT_CATALOGS.outboundCommands(),
            DEFAULT_CATALOGS.messageMutations(),
            DEFAULT_CATALOGS.messageTags());
    return new PircbotxInputParserHookInstaller(stsPolicies, catalogs)
        .createParser(bot, serverId, conn, sink);
  }

  private static UserHostmask source(String nick) {
    UserHostmask s = mock(UserHostmask.class);
    when(s.getNick()).thenReturn(nick);
    return s;
  }

  private static UserHostmask hostmask(String nick, String login, String hostname) {
    UserHostmask s = mock(UserHostmask.class);
    when(s.getNick()).thenReturn(nick);
    when(s.getLogin()).thenReturn(login);
    when(s.getHostname()).thenReturn(hostname);
    return s;
  }

  private static PircBotX dummyBot() {
    Configuration configuration =
        new Configuration.Builder()
            .setName("ircafe-test")
            .addServer("example.invalid", 6667)
            .buildConfiguration();
    return new PircBotX(configuration);
  }

  private static PircBotX dummyBot(ListenerManager listenerManager) {
    when(listenerManager.getListeners()).thenReturn(ImmutableSet.of());
    return new PircBotX(
        new Configuration.Builder()
            .setName("ircafe-test")
            .addServer("example.invalid", 6667)
            .setListenerManager(listenerManager)
            .buildConfiguration());
  }
}

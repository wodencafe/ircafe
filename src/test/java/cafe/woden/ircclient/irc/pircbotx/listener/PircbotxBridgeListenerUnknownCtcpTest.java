package cafe.woden.ircclient.irc.pircbotx.listener;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cafe.woden.ircclient.bouncer.internal.BouncerBackendRegistry;
import cafe.woden.ircclient.bouncer.spi.BouncerNetworkMappingStrategy;
import cafe.woden.ircclient.config.properties.SojuProperties;
import cafe.woden.ircclient.config.properties.ZncProperties;
import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.irc.ServerIrcEvent;
import cafe.woden.ircclient.irc.ircv3.Ircv3RuntimeTestFixtures;
import cafe.woden.ircclient.irc.pircbotx.state.PircbotxConnectionState;
import cafe.woden.ircclient.irc.playback.NoOpPlaybackCursorProvider;
import cafe.woden.ircclient.state.internal.ServerIsupportState;
import com.google.common.collect.ImmutableMap;
import io.reactivex.rxjava3.processors.FlowableProcessor;
import io.reactivex.rxjava3.processors.PublishProcessor;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.pircbotx.hooks.ListenerAdapter;
import org.pircbotx.hooks.events.UnknownEvent;

class PircbotxBridgeListenerUnknownCtcpTest {

  @Test
  void onUnknownEmitsCtcpRequestForCustomPrivateCtcp() throws Exception {
    FlowableProcessor<ServerIrcEvent> bus =
        PublishProcessor.<ServerIrcEvent>create().toSerialized();
    List<ServerIrcEvent> seen = new ArrayList<>();
    bus.subscribe(seen::add);

    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    conn.setSelfNickHint("me");
    ListenerAdapter listener = newListener(conn, bus);
    String line = ":alice!ident@host.example PRIVMSG me :\u0001WODEN hello world\u0001";
    UnknownEvent unknown =
        new UnknownEvent(
            null,
            "me",
            "alice",
            "PRIVMSG",
            line,
            List.of("me", "\u0001WODEN hello world\u0001"),
            ImmutableMap.of());

    listener.onUnknown(unknown);

    IrcEvent.CtcpRequestReceived ctcp =
        seen.stream()
            .map(ServerIrcEvent::event)
            .filter(IrcEvent.CtcpRequestReceived.class::isInstance)
            .map(IrcEvent.CtcpRequestReceived.class::cast)
            .findFirst()
            .orElse(null);

    assertNotNull(ctcp, "events=" + seen);
    assertEquals("alice", ctcp.from());
    assertEquals("WODEN", ctcp.command());
    assertEquals("hello world", ctcp.argument());
    assertNull(ctcp.channel());
  }

  @Test
  void onUnknownDropsPrivateCtcpThatIsNotAddressedToSelf() throws Exception {
    FlowableProcessor<ServerIrcEvent> bus =
        PublishProcessor.<ServerIrcEvent>create().toSerialized();
    List<ServerIrcEvent> seen = new ArrayList<>();
    bus.subscribe(seen::add);

    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    conn.setSelfNickHint("me");
    ListenerAdapter listener = newListener(conn, bus);
    String line = ":alice!ident@host.example PRIVMSG bob :\u0001WODEN ping\u0001";
    UnknownEvent unknown =
        new UnknownEvent(
            null,
            "bob",
            "alice",
            "PRIVMSG",
            line,
            List.of("bob", "\u0001WODEN ping\u0001"),
            ImmutableMap.of());

    listener.onUnknown(unknown);

    assertTrue(
        seen.stream()
            .map(ServerIrcEvent::event)
            .noneMatch(IrcEvent.CtcpRequestReceived.class::isInstance));
  }

  private static ListenerAdapter newListener(
      PircbotxConnectionState conn, FlowableProcessor<ServerIrcEvent> bus) {
    Ircv3RuntimeTestFixtures.Runtime runtime = Ircv3RuntimeTestFixtures.runtime();
    return new PircbotxBridgeListenerFactory(
            new BouncerBackendRegistry(List.<BouncerNetworkMappingStrategy>of()),
            null,
            new NoOpPlaybackCursorProvider(),
            new ServerIsupportState(),
            new SojuProperties(Map.of(), new SojuProperties.Discovery(false)),
            new ZncProperties(Map.of(), new ZncProperties.Discovery(false)),
            runtime.catalogs(),
            runtime.serverTime(),
            runtime.messageTags())
        .create(
            "libera",
            conn,
            bus,
            c -> {},
            (c, reason) -> {},
            (bot, fromNick, message) -> false,
            false);
  }
}

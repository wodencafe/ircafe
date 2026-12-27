package cafe.woden.ircclient.irc.pircbotx.listener;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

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
import com.google.common.collect.ImmutableSortedSet;
import io.reactivex.rxjava3.processors.FlowableProcessor;
import io.reactivex.rxjava3.processors.PublishProcessor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.pircbotx.Channel;
import org.pircbotx.User;
import org.pircbotx.hooks.ListenerAdapter;
import org.pircbotx.hooks.events.UnknownEvent;
import org.pircbotx.hooks.events.UserListEvent;

class PircbotxBridgeListenerRosterTest {

  @Test
  void emitRosterUsesNegotiatedPrefixCharactersAndRanks() throws Exception {
    FlowableProcessor<ServerIrcEvent> bus =
        PublishProcessor.<ServerIrcEvent>create().toSerialized();
    List<ServerIrcEvent> seen = new ArrayList<>();
    bus.subscribe(seen::add);

    ServerIsupportState isupportState = new ServerIsupportState();
    Ircv3RuntimeTestFixtures.Runtime runtime = Ircv3RuntimeTestFixtures.runtime();
    ListenerAdapter listener =
        new PircbotxBridgeListenerFactory(
                new BouncerBackendRegistry(List.<BouncerNetworkMappingStrategy>of()),
                null,
                new NoOpPlaybackCursorProvider(),
                isupportState,
                new SojuProperties(Map.of(), new SojuProperties.Discovery(false)),
                new ZncProperties(Map.of(), new ZncProperties.Discovery(false)),
                runtime.catalogs(),
                runtime.serverTime(),
                runtime.messageTags())
            .create(
                "libera",
                new PircbotxConnectionState("libera"),
                bus,
                c -> {},
                (c, reason) -> {},
                (bot, fromNick, message) -> false,
                false);

    listener.onUnknown(
        new UnknownEvent(
            null,
            "me",
            "irc.example",
            "005",
            ":irc.example 005 me PREFIX=(qaohv)!&@%+ :are supported by this server",
            List.of("me", "PREFIX=(qaohv)!&@%+"),
            ImmutableMap.of()));

    User owner = mock(User.class);
    when(owner.getNick()).thenReturn("alice");
    User voice = mock(User.class);
    when(voice.getNick()).thenReturn("bob");

    Channel channel = mock(Channel.class);
    when(channel.getName()).thenReturn("#ircafe");
    ImmutableSortedSet<User> users =
        ImmutableSortedSet.orderedBy(
                Comparator.comparing(User::getNick, String.CASE_INSENSITIVE_ORDER))
            .add(voice, owner)
            .build();
    ImmutableSortedSet<User> owners =
        ImmutableSortedSet.orderedBy(
                Comparator.comparing(User::getNick, String.CASE_INSENSITIVE_ORDER))
            .add(owner)
            .build();
    ImmutableSortedSet<User> voices =
        ImmutableSortedSet.orderedBy(
                Comparator.comparing(User::getNick, String.CASE_INSENSITIVE_ORDER))
            .add(voice)
            .build();
    ImmutableSortedSet<User> none =
        ImmutableSortedSet.orderedBy(
                Comparator.comparing(User::getNick, String.CASE_INSENSITIVE_ORDER))
            .build();
    when(channel.getUsers()).thenReturn(users);
    when(channel.getOwners()).thenReturn(owners);
    when(channel.getSuperOps()).thenReturn(none);
    when(channel.getOps()).thenReturn(none);
    when(channel.getHalfOps()).thenReturn(none);
    when(channel.getVoices()).thenReturn(voices);

    UserListEvent event = mock(UserListEvent.class);
    when(event.getChannel()).thenReturn(channel);
    listener.onUserList(event);

    ServerIrcEvent emitted = seen.getLast();
    IrcEvent.NickListUpdated nickListUpdated =
        assertInstanceOf(IrcEvent.NickListUpdated.class, emitted.event());

    assertEquals(
        List.of("alice", "bob"),
        nickListUpdated.nicks().stream().map(IrcEvent.NickInfo::nick).toList());
    assertEquals("!", nickListUpdated.nicks().get(0).prefix());
    assertEquals("+", nickListUpdated.nicks().get(1).prefix());
    assertEquals(1, nickListUpdated.operatorCount());
  }
}

package cafe.woden.ircclient.irc.pircbotx.listener;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import cafe.woden.ircclient.bouncer.api.BouncerDiscoveryEventPort;
import cafe.woden.ircclient.bouncer.internal.BouncerBackendRegistry;
import cafe.woden.ircclient.bouncer.spi.BouncerNetworkMappingStrategy;
import cafe.woden.ircclient.config.properties.SojuProperties;
import cafe.woden.ircclient.config.properties.ZncProperties;
import cafe.woden.ircclient.irc.ServerIrcEvent;
import cafe.woden.ircclient.irc.ircv3.Ircv3RuntimeTestFixtures;
import cafe.woden.ircclient.irc.pircbotx.state.PircbotxConnectionState;
import cafe.woden.ircclient.irc.playback.NoOpPlaybackCursorProvider;
import cafe.woden.ircclient.state.internal.ServerIsupportState;
import com.google.common.collect.ImmutableMap;
import io.reactivex.rxjava3.processors.FlowableProcessor;
import io.reactivex.rxjava3.processors.PublishProcessor;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.pircbotx.hooks.ListenerAdapter;
import org.pircbotx.hooks.events.UnknownEvent;

class PircbotxBridgeListenerBouncerDiscoveryTest {

  @Test
  void sojuAdapterWinsBeforeGenericFallbackWhenEnabled() throws Exception {
    FlowableProcessor<ServerIrcEvent> bus =
        PublishProcessor.<ServerIrcEvent>create().toSerialized();
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    BouncerDiscoveryEventPort bouncerEvents = mock(BouncerDiscoveryEventPort.class);
    ListenerAdapter listener = newListener(conn, bus, true, false, bouncerEvents);

    listener.onUnknown(
        unknownEvent(":bouncer.example BOUNCER NETWORK 123 name=Libera;caps=message-tags"));

    verify(bouncerEvents)
        .onNetworkDiscovered(
            argThat(
                network ->
                    "soju".equals(network.backendId())
                        && "123".equals(network.networkId())
                        && "Libera".equals(network.displayName())));
    assertTrue(conn.hasSojuDiscoveredNetwork("123"));
    assertFalse(conn.hasAnyGenericBouncerDiscoveredNetworks());
  }

  @Test
  void genericFallbackCapturesBouncerLineWhenSojuAdapterDisabled() throws Exception {
    FlowableProcessor<ServerIrcEvent> bus =
        PublishProcessor.<ServerIrcEvent>create().toSerialized();
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    BouncerDiscoveryEventPort bouncerEvents = mock(BouncerDiscoveryEventPort.class);
    ListenerAdapter listener = newListener(conn, bus, false, false, bouncerEvents);

    listener.onUnknown(
        unknownEvent(
            ":bouncer.example BOUNCER NETWORK NetA name=Libera;loginUser=alice/lib;caps=message-tags"));

    verify(bouncerEvents)
        .onNetworkDiscovered(
            argThat(
                network ->
                    "generic".equals(network.backendId())
                        && "NetA".equals(network.networkId())
                        && "alice/lib".equals(network.loginUserHint())
                        && network.hasCapability("message-tags")));
    assertFalse(conn.hasAnySojuDiscoveredNetworks());
    assertTrue(conn.hasGenericBouncerDiscoveredNetwork("neta"));
  }

  @Test
  void backendTaggedAsSojuIsIgnoredWhenSojuDiscoveryDisabled() throws Exception {
    FlowableProcessor<ServerIrcEvent> bus =
        PublishProcessor.<ServerIrcEvent>create().toSerialized();
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    BouncerDiscoveryEventPort bouncerEvents = mock(BouncerDiscoveryEventPort.class);
    ListenerAdapter listener = newListener(conn, bus, false, false, bouncerEvents);

    listener.onUnknown(
        unknownEvent(":bouncer.example BOUNCER NETWORK 123 backend=soju;name=Libera"));

    verify(bouncerEvents, never()).onNetworkDiscovered(any());
    assertFalse(conn.hasAnySojuDiscoveredNetworks());
    assertFalse(conn.hasAnyGenericBouncerDiscoveredNetworks());
  }

  private static ListenerAdapter newListener(
      PircbotxConnectionState conn,
      FlowableProcessor<ServerIrcEvent> bus,
      boolean sojuDiscoveryEnabled,
      boolean zncDiscoveryEnabled,
      BouncerDiscoveryEventPort bouncerEvents) {
    Ircv3RuntimeTestFixtures.Runtime runtime = Ircv3RuntimeTestFixtures.runtime();
    return new PircbotxBridgeListenerFactory(
            new BouncerBackendRegistry(List.<BouncerNetworkMappingStrategy>of()),
            bouncerEvents,
            new NoOpPlaybackCursorProvider(),
            new ServerIsupportState(),
            new SojuProperties(Map.of(), new SojuProperties.Discovery(sojuDiscoveryEnabled)),
            new ZncProperties(Map.of(), new ZncProperties.Discovery(zncDiscoveryEnabled)),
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

  private static UnknownEvent unknownEvent(String rawLine) {
    return new UnknownEvent(
        null, "*", "bouncer.example", "NOTICE", rawLine, List.of("*"), ImmutableMap.of());
  }
}

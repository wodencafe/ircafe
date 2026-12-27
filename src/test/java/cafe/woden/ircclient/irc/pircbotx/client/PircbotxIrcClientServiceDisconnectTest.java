package cafe.woden.ircclient.irc.pircbotx.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import cafe.woden.ircclient.bouncer.api.BouncerDiscoveryEventPort;
import cafe.woden.ircclient.bouncer.internal.BouncerBackendRegistry;
import cafe.woden.ircclient.bouncer.spi.BuiltInBouncerBackendIds;
import cafe.woden.ircclient.config.IrcPropertiesTestFixtures;
import cafe.woden.ircclient.config.api.CtcpReplyRuntimeConfigPort;
import cafe.woden.ircclient.config.api.QuitMessageRuntimeConfigPort;
import cafe.woden.ircclient.config.properties.SojuProperties;
import cafe.woden.ircclient.config.properties.ZncProperties;
import cafe.woden.ircclient.config.servers.ServerCatalog;
import cafe.woden.ircclient.irc.DisconnectRequestSource;
import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.irc.ServerIrcEvent;
import cafe.woden.ircclient.irc.ircv3.Ircv3RuntimeTestFixtures;
import cafe.woden.ircclient.irc.ircv3.Ircv3StsPolicyService;
import cafe.woden.ircclient.irc.pircbotx.listener.PircbotxBridgeListenerFactory;
import cafe.woden.ircclient.irc.pircbotx.parse.PircbotxInputParserHookInstaller;
import cafe.woden.ircclient.irc.pircbotx.state.PircbotxConnectionState;
import cafe.woden.ircclient.irc.playback.NoOpPlaybackCursorProvider;
import cafe.woden.ircclient.state.internal.ServerIsupportState;
import cafe.woden.ircclient.util.RxVirtualSchedulers;
import io.reactivex.rxjava3.subscribers.TestSubscriber;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class PircbotxIrcClientServiceDisconnectTest {

  @AfterEach
  void tearDownSchedulers() {
    RxVirtualSchedulers.shutdown();
  }

  @Test
  void disconnectWithoutActiveBotStillPublishesDisconnectedEvent() {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    PircbotxInputParserHookInstaller inputParserHookInstaller =
        mock(PircbotxInputParserHookInstaller.class);
    PircbotxBotFactory botFactory = mock(PircbotxBotFactory.class);
    CtcpReplyRuntimeConfigPort ctcpRuntimeConfig = mock(CtcpReplyRuntimeConfigPort.class);
    QuitMessageRuntimeConfigPort quitMessageRuntimeConfig =
        mock(QuitMessageRuntimeConfigPort.class);
    Ircv3StsPolicyService stsPolicies = mock(Ircv3StsPolicyService.class);
    BouncerBackendRegistry bouncerBackends = mock(BouncerBackendRegistry.class);
    BouncerDiscoveryEventPort bouncerDiscoveryEvents = mock(BouncerDiscoveryEventPort.class);
    PircbotxConnectionTimersRx timers = mock(PircbotxConnectionTimersRx.class);
    org.mockito.Mockito.when(bouncerBackends.backendIds())
        .thenReturn(
            Set.of(
                BuiltInBouncerBackendIds.SOJU,
                BuiltInBouncerBackendIds.ZNC,
                BuiltInBouncerBackendIds.GENERIC));
    ServerIsupportState serverIsupportState = new ServerIsupportState();
    Ircv3RuntimeTestFixtures.Runtime runtime = Ircv3RuntimeTestFixtures.runtime();
    PircbotxBridgeListenerFactory bridgeListenerFactory =
        new PircbotxBridgeListenerFactory(
            bouncerBackends,
            bouncerDiscoveryEvents,
            new NoOpPlaybackCursorProvider(),
            serverIsupportState,
            new SojuProperties(null, null),
            new ZncProperties(null, null),
            runtime.catalogs(),
            runtime.serverTime(),
            runtime.messageTags());

    PircbotxIrcClientService service =
        new PircbotxIrcClientService(
            IrcPropertiesTestFixtures.properties(),
            serverCatalog,
            inputParserHookInstaller,
            botFactory,
            bridgeListenerFactory,
            ctcpRuntimeConfig,
            quitMessageRuntimeConfig,
            stsPolicies,
            runtime.catalogs().outboundCommands(),
            bouncerBackends,
            bouncerDiscoveryEvents,
            timers,
            serverIsupportState);

    TestSubscriber<ServerIrcEvent> events = service.events().test();

    service.disconnect("libera").blockingAwait();

    events.awaitCount(1);
    events.assertValueCount(1);
    ServerIrcEvent emitted = events.values().getFirst();
    assertEquals("libera", emitted.serverId());
    IrcEvent.Disconnected disconnected =
        assertInstanceOf(IrcEvent.Disconnected.class, emitted.event());
    assertEquals("Client requested disconnect", disconnected.reason());

    verify(timers).cancelReconnect(any(PircbotxConnectionState.class));
    verify(timers).stopHeartbeat(any(PircbotxConnectionState.class));
    verify(bouncerDiscoveryEvents)
        .onOriginDisconnected(eq(BuiltInBouncerBackendIds.SOJU), eq("libera"));
    verify(bouncerDiscoveryEvents)
        .onOriginDisconnected(eq(BuiltInBouncerBackendIds.ZNC), eq("libera"));
    verify(bouncerDiscoveryEvents)
        .onOriginDisconnected(eq(BuiltInBouncerBackendIds.GENERIC), eq("libera"));
  }

  @Test
  void reconnectDisconnectDoesNotClearBouncerOriginNetworks() {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    PircbotxInputParserHookInstaller inputParserHookInstaller =
        mock(PircbotxInputParserHookInstaller.class);
    PircbotxBotFactory botFactory = mock(PircbotxBotFactory.class);
    CtcpReplyRuntimeConfigPort ctcpRuntimeConfig = mock(CtcpReplyRuntimeConfigPort.class);
    QuitMessageRuntimeConfigPort quitMessageRuntimeConfig =
        mock(QuitMessageRuntimeConfigPort.class);
    Ircv3StsPolicyService stsPolicies = mock(Ircv3StsPolicyService.class);
    BouncerBackendRegistry bouncerBackends = mock(BouncerBackendRegistry.class);
    BouncerDiscoveryEventPort bouncerDiscoveryEvents = mock(BouncerDiscoveryEventPort.class);
    PircbotxConnectionTimersRx timers = mock(PircbotxConnectionTimersRx.class);
    ServerIsupportState serverIsupportState = new ServerIsupportState();
    Ircv3RuntimeTestFixtures.Runtime runtime = Ircv3RuntimeTestFixtures.runtime();
    PircbotxBridgeListenerFactory bridgeListenerFactory =
        new PircbotxBridgeListenerFactory(
            bouncerBackends,
            bouncerDiscoveryEvents,
            new NoOpPlaybackCursorProvider(),
            serverIsupportState,
            new SojuProperties(null, null),
            new ZncProperties(null, null),
            runtime.catalogs(),
            runtime.serverTime(),
            runtime.messageTags());

    PircbotxIrcClientService service =
        new PircbotxIrcClientService(
            IrcPropertiesTestFixtures.properties(),
            serverCatalog,
            inputParserHookInstaller,
            botFactory,
            bridgeListenerFactory,
            ctcpRuntimeConfig,
            quitMessageRuntimeConfig,
            stsPolicies,
            runtime.catalogs().outboundCommands(),
            bouncerBackends,
            bouncerDiscoveryEvents,
            timers,
            serverIsupportState);

    TestSubscriber<ServerIrcEvent> events = service.events().test();

    service.disconnect("libera", null, DisconnectRequestSource.RECONNECT).blockingAwait();

    events.awaitCount(1);
    events.assertValueCount(1);
    ServerIrcEvent emitted = events.values().getFirst();
    assertEquals("libera", emitted.serverId());
    IrcEvent.Disconnected disconnected =
        assertInstanceOf(IrcEvent.Disconnected.class, emitted.event());
    assertEquals("Client requested disconnect", disconnected.reason());

    verify(timers).cancelReconnect(any(PircbotxConnectionState.class));
    verify(timers).stopHeartbeat(any(PircbotxConnectionState.class));
    verifyNoInteractions(bouncerDiscoveryEvents);
  }
}

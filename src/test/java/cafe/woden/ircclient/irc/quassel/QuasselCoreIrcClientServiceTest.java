package cafe.woden.ircclient.irc.quassel;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.config.IrcPropertiesTestFixtures;
import cafe.woden.ircclient.config.servers.ServerCatalog;
import cafe.woden.ircclient.irc.ChatHistoryEntry;
import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.irc.ServerIrcEvent;
import cafe.woden.ircclient.irc.backend.BackendNotAvailableException;
import cafe.woden.ircclient.irc.quassel.control.QuasselCoreControlPort;
import cafe.woden.ircclient.util.RxVirtualSchedulers;
import io.reactivex.rxjava3.observers.TestObserver;
import io.reactivex.rxjava3.subscribers.TestSubscriber;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

class QuasselCoreIrcClientServiceTest {

  /** Only stops a hung test. Waits end as soon as their condition holds, even on a slow machine. */
  private static final long ASYNC_WAIT_LIMIT_MS = 30_000L;

  private static final String RX_SHUTDOWN_GRACE_PROPERTY = "ircafe.rx.shutdown.grace.ms";

  private String previousRxShutdownGrace;

  @BeforeEach
  void shortenRxShutdownGrace() {
    previousRxShutdownGrace = System.getProperty(RX_SHUTDOWN_GRACE_PROPERTY);
    System.setProperty(RX_SHUTDOWN_GRACE_PROPERTY, "0");
  }

  @AfterEach
  void tearDownSchedulers() {
    try {
      RxVirtualSchedulers.shutdown();
    } finally {
      if (previousRxShutdownGrace == null) {
        System.clearProperty(RX_SHUTDOWN_GRACE_PROPERTY);
      } else {
        System.setProperty(RX_SHUTDOWN_GRACE_PROPERTY, previousRxShutdownGrace);
      }
    }
  }

  @Test
  void reportsQuasselCoreBackend() {
    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            mock(ServerCatalog.class),
            mock(QuasselCoreSocketConnector.class),
            mock(QuasselCoreProtocolProbe.class),
            mock(QuasselCoreAuthHandshake.class),
            mock(QuasselCoreDatastreamCodec.class));

    assertEquals("quassel-core", service.backendId());
    assertEquals(
        "Quassel Core backend is not connected", service.backendAvailabilityReason("quassel"));
  }

  @Test
  void disconnectWithoutASessionIsDeferredAndPublishesEachRequestOnTheIoScheduler() {
    var catalog = mock(ServerCatalog.class);
    var connector = mock(QuasselCoreSocketConnector.class);
    var probe = mock(QuasselCoreProtocolProbe.class);
    var handshake = mock(QuasselCoreAuthHandshake.class);
    var codec = mock(QuasselCoreDatastreamCodec.class);
    var service = QuasselRuntimeTestFixtures.service(catalog, connector, probe, handshake, codec);
    Thread caller = Thread.currentThread();
    var publishingThread = new java.util.concurrent.atomic.AtomicReference<Thread>();
    var events =
        service.events().doOnNext(ignored -> publishingThread.set(Thread.currentThread())).test();
    try {
      var disconnect = service.disconnect(" quassel ", " user close ");
      events.assertNoValues();
      assertEquals(
          "Quassel Core backend is not connected", service.backendAvailabilityReason("quassel"));

      disconnect.test().awaitDone(5, TimeUnit.SECONDS).assertComplete().assertNoErrors();
      assertEquals("user close", service.backendAvailabilityReason("quassel"));
      events.assertValueCount(1);
      assertTrue(publishingThread.get() != caller);
      assertEquals("quassel", events.values().getFirst().serverId());
      assertEquals(
          "user close",
          assertInstanceOf(IrcEvent.Disconnected.class, events.values().getFirst().event())
              .reason());

      service
          .disconnect("quassel")
          .test()
          .awaitDone(5, TimeUnit.SECONDS)
          .assertComplete()
          .assertNoErrors();
      events.assertValueCount(2);
      assertEquals(
          "Client requested disconnect",
          assertInstanceOf(IrcEvent.Disconnected.class, events.values().getLast().event())
              .reason());
      assertEquals("Client requested disconnect", service.backendAvailabilityReason("quassel"));
      org.mockito.Mockito.verifyNoInteractions(catalog, connector, probe, handshake, codec);
    } finally {
      events.cancel();
      service.shutdownNow();
    }
  }

  @Test
  void connectAndDisconnectEmitLifecycleEvents() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of()));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    connectAndAwaitEstablishedSession(service, events);

    assertEquals(3, events.values().size());
    IrcEvent.Connecting connecting =
        assertInstanceOf(IrcEvent.Connecting.class, events.values().get(0).event());
    assertEquals("irc.example.net", connecting.serverHost());
    assertEquals(4242, connecting.serverPort());
    IrcEvent.Connected connected =
        assertInstanceOf(IrcEvent.Connected.class, events.values().get(1).event());
    assertEquals("quassel", connected.nick());
    IrcEvent.ConnectionFeaturesUpdated updated =
        assertInstanceOf(IrcEvent.ConnectionFeaturesUpdated.class, events.values().get(2).event());
    assertTrue(updated.source().contains("quassel-probe protocol=datastream"));

    assertEquals("quassel", service.currentNick("quassel").orElseThrow());
    assertEquals("", service.backendAvailabilityReason("quassel"));

    service.sendPrivateMessage("quassel", "alice", "hello").blockingAwait();
    Map<?, ?> sessions =
        assertInstanceOf(Map.class, ReflectionTestUtils.getField(service, "sessions"));
    QuasselCoreTargetNetworkHints hints =
        assertInstanceOf(
            QuasselCoreTargetNetworkHints.class,
            ReflectionTestUtils.getField(sessions.get("quassel"), "targetNetworkHints"));
    assertEquals(1, hints.networkIdForTarget("alice"));

    service.disconnect("quassel").blockingAwait();
    events.awaitCount(4);

    assertEquals(-1, hints.networkIdForTarget("alice"));
    IrcEvent.Disconnected disconnected =
        assertInstanceOf(IrcEvent.Disconnected.class, events.values().get(3).event());
    assertEquals("Client requested disconnect", disconnected.reason());
    assertTrue(service.currentNick("quassel").isEmpty());
    verify(connector).connect(server);
    verify(protocolProbe).negotiate(socket);
    verify(authHandshake).authenticate(socket, server);
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"   ", " alice "})
  void connectionAdmissionIsDeferredAndDuplicatesDoNotOpenAnotherTransport(String configuredNick)
      throws Exception {
    var catalog = mock(ServerCatalog.class);
    var connector = mock(QuasselCoreSocketConnector.class);
    var probe = mock(QuasselCoreProtocolProbe.class);
    var auth = mock(QuasselCoreAuthHandshake.class);
    var codec = mock(QuasselCoreDatastreamCodec.class);
    var server =
        IrcPropertiesTestFixtures.serverBuilder("quassel")
            .port(4242)
            .nick(configuredNick)
            .backend(IrcProperties.Server.Backend.QUASSEL_CORE)
            .build();
    var socket = mock(Socket.class);
    var opening = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var closed = new CountDownLatch(1);
    when(catalog.require("quassel")).thenReturn(server);
    when(connector.connect(server))
        .thenAnswer(
            invocation -> {
              opening.countDown();
              assertTrue(release.await(5, TimeUnit.SECONDS));
              return socket;
            });
    org.mockito.Mockito.doAnswer(
            invocation -> {
              closed.countDown();
              return null;
            })
        .when(socket)
        .close();
    var service = QuasselRuntimeTestFixtures.service(catalog, connector, probe, auth, codec);
    var events = service.events().test();
    try {
      var connect = service.connect(" quassel ");
      events.assertNoValues();
      org.mockito.Mockito.verifyNoInteractions(catalog, connector, probe, auth, codec);
      connect.test().awaitDone(5, TimeUnit.SECONDS).assertComplete().assertNoErrors();
      assertTrue(opening.await(5, TimeUnit.SECONDS));
      events.assertValueCount(1);
      var connecting =
          assertInstanceOf(IrcEvent.Connecting.class, events.values().getFirst().event());
      assertEquals("quassel", events.values().getFirst().serverId());
      assertEquals(server.host(), connecting.serverHost());
      assertEquals(server.port(), connecting.serverPort());
      assertEquals(" alice ".equals(configuredNick) ? "alice" : "quassel-user", connecting.nick());

      service
          .connect("quassel")
          .test()
          .awaitDone(5, TimeUnit.SECONDS)
          .assertComplete()
          .assertNoErrors();
      events.assertValueCount(1);
      verify(catalog, times(2)).require("quassel");
      verify(connector).connect(server);
      org.mockito.Mockito.verifyNoInteractions(probe, auth, codec);
    } finally {
      service.shutdownNow();
      release.countDown();
      assertTrue(closed.await(5, TimeUnit.SECONDS));
      events.cancel();
    }
  }

  @Test
  void disconnectClearsSessionStateDespiteTaskDisposalFailureAndReconnectStartsFresh()
      throws Exception {
    ServerCatalog catalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe probe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake handshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec codec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket first = new BlockingSocket();
    BlockingSocket second = new BlockingSocket();
    var oldBuffer = new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#same");
    var newBuffer = new QuasselCoreDatastreamCodec.BufferInfoValue(22, 2, 0x02, -1, "#same");
    when(catalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(first, second);
    when(probe.negotiate(any()))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(handshake.authenticate(any(), eq(server)))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult(
                "quassel", 1, List.of(1), Map.of(11, oldBuffer)),
            new QuasselCoreAuthHandshake.AuthResult(
                "quassel", 2, List.of(2), Map.of(22, newBuffer)));
    var service = QuasselRuntimeTestFixtures.service(catalog, connector, probe, handshake, codec);
    var events = service.events().test();
    try {
      connectAndAwaitEstablishedSession(service, events);
      first.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                  "Network",
                  "1",
                  "sync()",
                  Map.of(
                      "networkName",
                      "Old",
                      "isConnected",
                      true,
                      "capsEnabled",
                      List.of("message-tags")))));
      first.writeInbound(
          encodeRpcCall(
              codec,
              "2displayMsg(Message)",
              List.of(
                  new QuasselCoreDatastreamCodec.MessageValue(
                      100L, 1_700_000_000L, 0x0001, 0, oldBuffer, "alice!u@h", "old message"))));
      first.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                  "BufferSyncer",
                  "",
                  "setMarkerLine",
                  11,
                  200)));
      first.writeInbound(
          encodeRpcCall(
              codec, "2displayStatusMsg(QString,QString)", List.of("", "old-session-ready")));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ServerResponseLine line
                  && line.message().contains("old-session-ready"));
      Map<?, ?> sessions =
          assertInstanceOf(Map.class, ReflectionTestUtils.getField(service, "sessions"));
      var old = assertInstanceOf(QuasselCoreSession.class, sessions.get("quassel"));
      assertTrue(service.isMessageTagsAvailable("quassel"));
      assertTrue(old.history.timestampForMsgId("#same", 100) > 0);
      var oldReadTask = old.readLoopTask.get();
      var cancelled = new java.util.concurrent.atomic.AtomicInteger();
      old.readiness.fallbackTask.set(
          io.reactivex.rxjava3.disposables.Disposable.fromRunnable(
              () -> {
                cancelled.incrementAndGet();
                throw new IllegalStateException("readiness cancellation failed");
              }));
      service
          .disconnect("quassel", "test close")
          .test()
          .awaitDone(2, TimeUnit.SECONDS)
          .assertComplete()
          .assertNoErrors();
      assertEquals(1, cancelled.get());
      assertTrue(first.isClosed());
      assertTrue(oldReadTask.isDisposed());
      assertTrue(old.buffers.values().isEmpty());
      assertTrue(old.networks.displayNames().isEmpty());
      assertFalse(old.features.hasObservedCapabilities());
      assertEquals(-1, old.history.timestampForMsgId("#same", 100));
      assertNull(old.pendingReadMarkers.takeBufferForMessage(200));
      assertEquals(-1, old.targetNetworkHints.networkIdForTarget("#same"));
      assertEquals("test close", old.closeReason.get());
      assertEquals(
          1,
          events.values().stream()
              .map(ServerIrcEvent::event)
              .filter(IrcEvent.Disconnected.class::isInstance)
              .count());

      connectAndAwaitEstablishedSession(service, events);
      var fresh = assertInstanceOf(QuasselCoreSession.class, sessions.get("quassel"));
      assertTrue(old != fresh);
      assertEquals("quassel", fresh.nicks.current());
      assertEquals("quassel", fresh.nicks.forNetwork(2));
      assertEquals(2, fresh.targetNetworkHints.networkIdForTarget("#same"));
      assertFalse(service.isMessageTagsAvailable("quassel"));
      assertEquals(-1, fresh.history.timestampForMsgId("#same", 100));
      second.writeInbound(
          encodeRpcCall(
              codec,
              "2displayMsg(Message)",
              List.of(
                  new QuasselCoreDatastreamCodec.MessageValue(
                      200L, 1_700_000_010L, 0x0001, 0, newBuffer, "bob!u@h", "fresh message"))));
      second.writeInbound(
          encodeRpcCall(
              codec, "2displayStatusMsg(QString,QString)", List.of("", "fresh-session-ready")));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ServerResponseLine line
                  && line.message().contains("fresh-session-ready"));
      assertFalse(
          events.values().stream()
              .map(ServerIrcEvent::event)
              .anyMatch(IrcEvent.ReadMarkerObserved.class::isInstance));
    } finally {
      service.shutdownNow();
      first.close();
      second.close();
      events.cancel();
    }
  }

  @Test
  void networkConnectIsRejectedUntilAuthenticationCompletes() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec =
        org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    CountDownLatch authenticationStarted = new CountDownLatch(1);
    CountDownLatch releaseAuthentication = new CountDownLatch(1);

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(authHandshake.authenticate(socket, server))
        .thenAnswer(
            invocation -> {
              authenticationStarted.countDown();
              assertTrue(
                  releaseAuthentication.await(5, TimeUnit.SECONDS),
                  "test should release authentication");
              return new QuasselCoreAuthHandshake.AuthResult("quassel", 5, List.of(5), Map.of());
            });

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    try {
      service.connect("quassel").blockingAwait();
      assertTrue(authenticationStarted.await(2, TimeUnit.SECONDS));
      events.awaitCount(3);
      assertInstanceOf(IrcEvent.ConnectionFeaturesUpdated.class, events.values().get(2).event());
      assertFalse(service.hasEstablishedQuasselCoreSession("quassel"));

      service
          .quasselCoreConnectNetwork("quassel", "5")
          .test()
          .awaitDone(2, TimeUnit.SECONDS)
          .assertError(
              error ->
                  error instanceof BackendNotAvailableException unavailable
                      && unavailable.detail().contains("handshake is not complete"));
      org.mockito.Mockito.verifyNoInteractions(datastreamCodec);
    } finally {
      releaseAuthentication.countDown();
      try {
        awaitEstablishedSession(service, "quassel");
      } finally {
        service.disconnect("quassel").blockingAwait();
        events.cancel();
      }
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void cancellationWhileSocketIsOpeningStopsBeforeNegotiation(boolean shutdown) throws Exception {
    ServerCatalog catalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe probe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake auth = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec codec = mock(QuasselCoreDatastreamCodec.class);
    IrcProperties.Server server = server();
    Socket socket = mock(Socket.class);
    var opening = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var closed = new CountDownLatch(1);
    when(catalog.require("quassel")).thenReturn(server);
    when(connector.connect(server))
        .thenAnswer(
            invocation -> {
              opening.countDown();
              assertTrue(release.await(5, TimeUnit.SECONDS));
              return socket;
            });
    org.mockito.Mockito.doAnswer(
            invocation -> {
              closed.countDown();
              return null;
            })
        .when(socket)
        .close();
    var service = QuasselRuntimeTestFixtures.service(catalog, connector, probe, auth, codec);
    var events = service.events().test();
    try {
      service.connect("quassel").blockingAwait();
      assertTrue(opening.await(5, TimeUnit.SECONDS));
      if (shutdown) service.shutdownNow();
      else service.disconnect("quassel", "cancel opening").blockingAwait();
      release.countDown();
      assertTrue(closed.await(5, TimeUnit.SECONDS));
      verify(socket).close();
      org.mockito.Mockito.verifyNoInteractions(probe, auth, codec);
      assertInstanceOf(IrcEvent.Connecting.class, events.values().getFirst().event());
      assertEquals(shutdown ? 1 : 2, events.values().size());
      if (!shutdown) {
        assertEquals(
            "cancel opening",
            assertInstanceOf(IrcEvent.Disconnected.class, events.values().getLast().event())
                .reason());
        assertEquals("cancel opening", service.backendAvailabilityReason("quassel"));
      }
    } finally {
      release.countDown();
      service.shutdownNow();
      events.cancel();
    }
  }

  @Test
  void disconnectReasonWinsWhenReadLoopSeesEofDuringClose() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    CountDownLatch releaseClose = new CountDownLatch(1);
    socket.delayCloseReturnUntil(releaseClose);
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of()));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    connectAndAwaitEstablishedSession(service, events);

    TestObserver<Void> disconnect = service.disconnect("quassel").test();
    assertTrue(socket.awaitCloseStarted(), "disconnect should close the socket");
    events.awaitCount(4);

    IrcEvent.Disconnected disconnected =
        assertInstanceOf(IrcEvent.Disconnected.class, events.values().get(3).event());
    assertEquals("Client requested disconnect", disconnected.reason());
    assertEquals(
        1,
        events.values().stream()
            .map(ServerIrcEvent::event)
            .filter(IrcEvent.Disconnected.class::isInstance)
            .count());

    releaseClose.countDown();
    disconnect.awaitDone(2, TimeUnit.SECONDS).assertComplete();
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void inboundTransportFailurePreservesEventsAndDisposesSessionResources(boolean eof)
      throws Exception {
    ServerCatalog catalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe probe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake handshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec codec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    when(catalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(probe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(handshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of()));
    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(catalog, connector, probe, handshake, codec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    var failingSession = new java.util.concurrent.atomic.AtomicReference<QuasselCoreSession>();
    var errorObserver =
        service
            .events()
            .filter(event -> event.event() instanceof IrcEvent.Error)
            .doOnNext(
                event -> {
                  // Simulate a sync callback reaching readiness while the failure event is
                  // delivered.
                  failingSession.get().readiness.observeSync();
                  failingSession.get().readiness.emitIfReady();
                })
            .test();
    try {
      connectAndAwaitEstablishedSession(service, events);
      Map<?, ?> sessions =
          assertInstanceOf(Map.class, ReflectionTestUtils.getField(service, "sessions"));
      QuasselCoreSession session =
          assertInstanceOf(QuasselCoreSession.class, sessions.get("quassel"));
      failingSession.set(session);
      awaitCondition(() -> session.readiness.fallbackTask.get() != null);
      var readinessTask = session.readiness.fallbackTask.get();
      socket.writeInbound(
          encodeRpcCall(
              codec, "2displayStatusMsg(QString,QString)", List.of("", "reader-barrier")));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ServerResponseLine line
                  && line.message().contains("reader-barrier"));
      if (eof) {
        socket.endInbound();
      } else {
        socket.writeInbound(new byte[] {0, 0, 0, 0});
      }
      awaitEvent(events, IrcEvent.Disconnected.class::isInstance);
      assertTrue(socket.awaitCloseStarted());
      awaitCondition(() -> !sessions.containsKey("quassel"));

      String reason =
          eof
              ? "Quassel Core connection closed"
              : "Connection error: invalid Quassel datastream frame size: 0";
      List<IrcEvent> failures =
          events.values().stream()
              .map(ServerIrcEvent::event)
              .filter(
                  event ->
                      event instanceof IrcEvent.Error || event instanceof IrcEvent.Disconnected)
              .toList();
      assertEquals(eof ? 1 : 2, failures.size());
      errorObserver.assertNoErrors().assertValueCount(eof ? 0 : 1);
      if (!eof) {
        IrcEvent.Error error = assertInstanceOf(IrcEvent.Error.class, failures.getFirst());
        assertEquals(reason, error.message());
        assertInstanceOf(IOException.class, error.cause());
      }
      assertEquals(
          reason, assertInstanceOf(IrcEvent.Disconnected.class, failures.getLast()).reason());
      assertEquals(reason, service.backendAvailabilityReason("quassel"));
      assertTrue(readinessTask.isDisposed());
      assertNull(session.readiness.fallbackTask.get());
      assertNull(session.socketRef.get());
      assertFalse(service.hasEstablishedQuasselCoreSession("quassel"));
      assertTrue(service.currentNick("quassel").isEmpty());
      session.readiness.scheduleFallback();
      session.readiness.observeSync();
      session.readiness.emitIfReady();
      assertNull(session.readiness.fallbackTask.get());
      assertFalse(
          events.values().stream()
              .map(ServerIrcEvent::event)
              .anyMatch(IrcEvent.ConnectionReady.class::isInstance));
    } finally {
      errorObserver.cancel();
      events.cancel();
      service.shutdownNow();
      socket.close();
    }
  }

  @Test
  void sendRawUsesQuasselRpcSendInputAfterSessionHandshake() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec =
        org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of()));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    connectAndAwaitEstablishedSession(service, events);

    service.sendRaw("quassel", "WHOIS alice").blockingAwait();

    verify(datastreamCodec)
        .writeSignalProxyRpcCall(
            socket.getOutputStream(),
            "2sendInput(BufferInfo,QString)",
            List.of(
                new QuasselCoreDatastreamCodec.BufferInfoValue(-1, 1, 0x01, -1, ""),
                "/QUOTE WHOIS alice"));
    service.sendRaw("quassel", "  PRIVMSG #ircafe :\u0001ACTION waves\u0001  ").blockingAwait();
    verify(datastreamCodec)
        .writeSignalProxyRpcCall(
            socket.getOutputStream(),
            "2sendInput(BufferInfo,QString)",
            List.of(
                new QuasselCoreDatastreamCodec.BufferInfoValue(-1, 1, 0x02, -1, "#ircafe"),
                "/QUOTE PRIVMSG #ircafe :\u0001ACTION waves\u0001"));
  }

  @Test
  void sendToChannelUsesMatchingBufferNetworkWhenAvailable() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec =
        org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue net2Buffer =
        new QuasselCoreDatastreamCodec.BufferInfoValue(20, 2, 0x02, -1, "#other");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult(
                "quassel", 1, List.of(1, 2), Map.of(20, net2Buffer)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    connectAndAwaitEstablishedSession(service, events);

    service.sendToChannel("quassel", "#other", "hello net2").blockingAwait();

    verify(datastreamCodec)
        .writeSignalProxyRpcCall(
            socket.getOutputStream(),
            "2sendInput(BufferInfo,QString)",
            List.of(net2Buffer, "hello net2"));
  }

  @Test
  void qualifiedTargetRoutesSendAndHistoryToNamedNetworkBuffer() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec =
        org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue net1Buffer =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#dupe");
    QuasselCoreDatastreamCodec.BufferInfoValue net2Buffer =
        new QuasselCoreDatastreamCodec.BufferInfoValue(22, 2, 0x02, -1, "#dupe");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult(
                "quassel", 1, List.of(1, 2), Map.of(11, net1Buffer, 22, net2Buffer)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    connectAndAwaitEstablishedSession(service, events);

    service.sendToChannel("quassel", "#dupe{net:network-2}", "reply net2").blockingAwait();
    service
        .requestChatHistoryBefore("quassel", "#dupe{net:network-2}", "msgid=100", 20)
        .blockingAwait();

    verify(datastreamCodec)
        .writeSignalProxyRpcCall(
            socket.getOutputStream(),
            "2sendInput(BufferInfo,QString)",
            List.of(net2Buffer, "reply net2"));
    verify(datastreamCodec)
        .writeSignalProxySync(
            socket.getOutputStream(),
            "BacklogManager",
            "",
            "requestBacklog",
            List.of(
                new QuasselCoreDatastreamCodec.UserTypeValue("BufferId", 22),
                new QuasselCoreDatastreamCodec.UserTypeValue("MsgId", -1),
                new QuasselCoreDatastreamCodec.UserTypeValue("MsgId", 100),
                20,
                0));
  }

  @ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(
      strings = {"rpc", "BufferSyncer", "BufferViewConfig"})
  void partialBufferUpdatesPreserveRoutingAndRemovalForgetsTheCachedBuffer(String source)
      throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec codec = org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    var known = new QuasselCoreDatastreamCodec.BufferInfoValue(22, 2, 0x02, 77, "#other");
    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult(
                "quassel", 1, List.of(1, 2), Map.of(22, known)));
    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, codec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    try {
      connectAndAwaitEstablishedSession(service, events);
      var partial = new QuasselCoreDatastreamCodec.BufferInfoValue(22, 0, 0, -1, " ");
      if ("rpc".equals(source)) {
        socket.writeInbound(
            encodeRpcCall(codec, "2bufferInfoUpdated(BufferInfo)", List.of(partial)));
      } else {
        socket.writeInbound(
            encodeSignalProxyFrame(
                List.of(
                    QuasselCoreDatastreamCodec.SIGNAL_PROXY_INIT_DATA,
                    source,
                    "global",
                    Map.of("nested", List.of(partial)))));
      }
      socket.writeInbound(
          encodeRpcCall(
              codec,
              "2displayStatusMsg(QString,QString)",
              List.of("network", "buffer update complete")));
      awaitEvent(
          events,
          ev ->
              ev instanceof IrcEvent.ServerResponseLine response
                  && response.message().contains("buffer update complete"));
      service.sendToChannel("quassel", "#other{net:network-2}", "cached buffer").blockingAwait();
      verify(codec)
          .writeSignalProxyRpcCall(
              socket.getOutputStream(),
              "2sendInput(BufferInfo,QString)",
              List.of(known, "cached buffer"));

      socket.writeInbound(encodeRpcCall(codec, "2bufferInfoRemoved(BufferInfo)", List.of(known)));
      socket.writeInbound(
          encodeRpcCall(
              codec,
              "2displayStatusMsg(QString,QString)",
              List.of("network", "buffer removal complete")));
      awaitEvent(
          events,
          ev ->
              ev instanceof IrcEvent.ServerResponseLine response
                  && response.message().contains("buffer removal complete"));
      service.sendToChannel("quassel", "#other{net:network-2}", "ephemeral buffer").blockingAwait();
      verify(codec)
          .writeSignalProxyRpcCall(
              socket.getOutputStream(),
              "2sendInput(BufferInfo,QString)",
              List.of(
                  new QuasselCoreDatastreamCodec.BufferInfoValue(-1, 2, 0x02, -1, "#other"),
                  "ephemeral buffer"));
      assertThrows(
          BackendNotAvailableException.class,
          () ->
              service
                  .requestChatHistoryBefore("quassel", "#other{net:network-2}", "msgid=100", 20)
                  .blockingAwait());
    } finally {
      events.cancel();
      service.shutdownNow();
    }
  }

  @Test
  void capabilityFlagsReflectQuasselParityDefaults() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of()));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    assertFalse(service.isChatHistoryAvailable("quassel"));
    assertFalse(service.isEchoMessageAvailable("quassel"));

    try {
      connectAndAwaitEstablishedSession(service, events);
      Map<?, ?> sessions =
          assertInstanceOf(Map.class, ReflectionTestUtils.getField(service, "sessions"));
      var networks = mock(QuasselCoreNetworkCatalog.class);
      ReflectionTestUtils.setField(sessions.get("quassel"), "networks", networks);

      assertTrue(service.isChatHistoryAvailable("quassel"));
      assertTrue(service.isEchoMessageAvailable("quassel"));
      assertFalse(service.isDraftReplyAvailable("quassel"));
      assertFalse(service.isDraftReactAvailable("quassel"));
      assertFalse(service.isDraftUnreactAvailable("quassel"));
      assertFalse(service.isExperimentalMessageEditAvailable("quassel"));
      assertFalse(service.isMessageRedactionAvailable("quassel"));
      assertFalse(service.isTypingAvailable("quassel"));
      assertFalse(service.isReadMarkerAvailable("quassel"));
      assertFalse(service.isLabeledResponseAvailable("quassel"));
      assertFalse(service.isStandardRepliesAvailable("quassel"));
      assertFalse(service.isMonitorAvailable("quassel"));
      assertEquals(0, service.negotiatedMonitorLimit("quassel"));
      assertEquals(0L, service.negotiatedMultilineMaxBytes("quassel"));
      assertEquals(0, service.negotiatedMultilineMaxLines("quassel"));
      org.mockito.Mockito.verifyNoInteractions(networks);
      assertEquals(
          "typing support status is not yet available from Quassel backend state",
          service.typingAvailabilityReason("quassel"));
    } finally {
      events.cancel();
      service.shutdownNow();
    }
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "PRIVMSG|:hello #dupe{net:network-2}",
        "NOTICE|:hello #dupe{net:network-2}",
        "TAGMSG|''",
        "MARKREAD|timestamp=2026-10-05T12:00:00.000Z",
        "REDACT|42 :reason #dupe{net:network-2}"
      })
  void sendRawRoutesQualifiedCommandsAndPreservesTheirEnvelopes(String command, String trailing)
      throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec =
        org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue net1Buffer =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#dupe");
    QuasselCoreDatastreamCodec.BufferInfoValue net2Buffer =
        new QuasselCoreDatastreamCodec.BufferInfoValue(22, 2, 0x02, -1, "#dupe");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult(
                "quassel", 1, List.of(1, 2), Map.of(11, net1Buffer, 22, net2Buffer)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    try {
      connectAndAwaitEstablishedSession(service, events);
      String prefix = "@label=#dupe{net:network-2}  :nick!user@host " + command + "  ";
      String suffix = trailing.isEmpty() ? "" : "   " + trailing;

      service.sendRaw("quassel", prefix + "#dupe{net:NETWORK-2}" + suffix).blockingAwait();

      verify(datastreamCodec)
          .writeSignalProxyRpcCall(
              socket.getOutputStream(),
              "2sendInput(BufferInfo,QString)",
              List.of(net2Buffer, "/QUOTE " + prefix + "#dupe" + suffix));
    } finally {
      events.cancel();
      service.shutdownNow();
    }
  }

  @Test
  void sendTypingUsesTargetAwareRoutingAndNormalizedState() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec =
        org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue net1Buffer =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#dupe");
    QuasselCoreDatastreamCodec.BufferInfoValue net2Buffer =
        new QuasselCoreDatastreamCodec.BufferInfoValue(22, 2, 0x02, -1, "#dupe");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult(
                "quassel", 1, List.of(1, 2), Map.of(11, net1Buffer, 22, net2Buffer)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                "Network".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "1".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "sync()".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Map.of("capsEnabled", List.of("message-tags")))));
    long typingReadyDeadline = System.currentTimeMillis() + 2_000L;
    while (!service.isTypingAvailable("quassel")
        && System.currentTimeMillis() < typingReadyDeadline) {
      Thread.sleep(10L);
    }
    assertTrue(service.isTypingAvailable("quassel"));
    assertTrue(service.isDraftReplyAvailable("quassel"));
    assertTrue(service.isDraftReactAvailable("quassel"));
    assertTrue(service.isDraftUnreactAvailable("quassel"));

    service.sendTyping("quassel", "#dupe{net:network-2}", "composing").blockingAwait();

    verify(datastreamCodec)
        .writeSignalProxyRpcCall(
            socket.getOutputStream(),
            "2sendInput(BufferInfo,QString)",
            List.of(net2Buffer, "/QUOTE @+typing=active TAGMSG #dupe"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"requestSetMarkerLine", "requestSetLastSeenMsg"})
  void nativeReadMarkerFailureKeepsQualifiedBufferAndDoesNotFallBackOrRetry(String failingSlot)
      throws Exception {
    ServerCatalog catalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe probe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake handshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec codec = org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    var primary = new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#ircafe");
    var secondary = new QuasselCoreDatastreamCodec.BufferInfoValue(22, 2, 0x02, -1, "#ircafe");
    when(catalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(probe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(handshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult(
                "quassel", 1, List.of(1, 2), Map.of(11, primary, 22, secondary)));
    var service = QuasselRuntimeTestFixtures.service(catalog, connector, probe, handshake, codec);
    var events = service.events().test();
    try {
      connectAndAwaitEstablishedSession(service, events);
      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                  "Network",
                  "2",
                  "sync()",
                  Map.of("networkName", "Secondary", "capsEnabled", List.of("read-marker")))));
      socket.writeInbound(
          encodeRpcCall(
              codec,
              "2displayMsg(Message)",
              List.of(
                  new QuasselCoreDatastreamCodec.MessageValue(
                      100L, 1_700_000_000L, 0x0001, 0, primary, "alice!u@h", "primary message"))));
      socket.writeInbound(
          encodeRpcCall(
              codec,
              "2displayMsg(Message)",
              List.of(
                  new QuasselCoreDatastreamCodec.MessageValue(
                      200L,
                      1_700_000_000L,
                      0x0001,
                      0,
                      secondary,
                      "bob!u@h",
                      "secondary message"))));
      socket.writeInbound(
          encodeRpcCall(
              codec, "2displayStatusMsg(QString,QString)", List.of("", "marker-write-baseline")));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ServerResponseLine line
                  && line.message().contains("marker-write-baseline"));
      assertTrue(service.isReadMarkerAvailable("quassel"));

      IOException failure = new IOException("partial native marker write");
      org.mockito.Mockito.doThrow(failure)
          .when(codec)
          .writeSignalProxySync(any(), eq("BufferSyncer"), eq(""), eq(failingSlot), any());
      service
          .sendReadMarker(
              "quassel", "#ircafe{net:secondary}", Instant.ofEpochSecond(1_700_000_001L))
          .test()
          .awaitDone(2, TimeUnit.SECONDS)
          .assertError(failure);
      var params =
          List.<Object>of(
              new QuasselCoreDatastreamCodec.UserTypeValue("BufferId", 22),
              new QuasselCoreDatastreamCodec.UserTypeValue("MsgId", 200));
      verify(codec, times(1))
          .writeSignalProxySync(
              socket.getOutputStream(), "BufferSyncer", "", "requestSetMarkerLine", params);
      int lastSeenWrites = "requestSetLastSeenMsg".equals(failingSlot) ? 1 : 0;
      verify(codec, times(lastSeenWrites))
          .writeSignalProxySync(
              socket.getOutputStream(), "BufferSyncer", "", "requestSetLastSeenMsg", params);
      verify(codec, org.mockito.Mockito.never())
          .writeSignalProxyRpcCall(any(), eq("2sendInput(BufferInfo,QString)"), any());

      service
          .requestChatHistoryLatest("quassel", "#ircafe{net:secondary}", "*", 25)
          .blockingAwait();
      verify(codec)
          .writeSignalProxySync(
              socket.getOutputStream(),
              "BacklogManager",
              "",
              "requestBacklog",
              List.of(
                  new QuasselCoreDatastreamCodec.UserTypeValue("BufferId", 22),
                  new QuasselCoreDatastreamCodec.UserTypeValue("MsgId", -1),
                  new QuasselCoreDatastreamCodec.UserTypeValue("MsgId", -1),
                  25,
                  0));
      service.sendToChannel("quassel", "#ircafe{net:secondary}", "next message").blockingAwait();
      verify(codec)
          .writeSignalProxyRpcCall(
              socket.getOutputStream(),
              "2sendInput(BufferInfo,QString)",
              List.of(secondary, "next message"));
      org.mockito.Mockito.doCallRealMethod()
          .when(codec)
          .writeSignalProxySync(any(), eq("BufferSyncer"), eq(""), eq(failingSlot), any());
      service
          .sendReadMarker(
              "quassel", "#ircafe{net:secondary}", Instant.ofEpochSecond(1_700_000_001L))
          .blockingAwait();
      verify(codec, times(2))
          .writeSignalProxySync(
              socket.getOutputStream(), "BufferSyncer", "", "requestSetMarkerLine", params);
      verify(codec, times(lastSeenWrites + 1))
          .writeSignalProxySync(
              socket.getOutputStream(), "BufferSyncer", "", "requestSetLastSeenMsg", params);
    } finally {
      service.shutdownNow();
      events.cancel();
    }
  }

  @Test
  void sendReadMarkerPrefersBufferSyncerWhenMessageAnchorIsKnown() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec =
        org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue chan =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#ircafe");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of(11, chan)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_INIT_DATA,
                "BufferSyncer",
                "",
                "MarkerLines",
                List.of())));
    long readMarkerReadyDeadline = System.currentTimeMillis() + 2_000L;
    while (!service.isReadMarkerAvailable("quassel")
        && System.currentTimeMillis() < readMarkerReadyDeadline) {
      Thread.sleep(10L);
    }

    assertTrue(service.isReadMarkerAvailable("quassel"));
    assertFalse(service.isMessageTagsAvailable("quassel"));
    assertThrows(
        IllegalStateException.class,
        () ->
            service.sendReadMarker("quassel", "#ircafe", java.time.Instant.now()).blockingAwait());

    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(
                new QuasselCoreDatastreamCodec.MessageValue(
                    100L, 1_700_000_000L, 0x0001, 0, chan, "alice!u@h", "older"))));
    long historyObservedDeadline = System.currentTimeMillis() + 2_000L;
    while (events.values().stream()
            .map(ServerIrcEvent::event)
            .noneMatch(
                ev ->
                    ev instanceof IrcEvent.ChannelMessage msg
                        && "100".equals(msg.messageId())
                        && "#ircafe".equals(msg.channel()))
        && System.currentTimeMillis() < historyObservedDeadline) {
      Thread.sleep(10L);
    }

    service
        .sendReadMarker("quassel", "#ircafe", java.time.Instant.ofEpochSecond(1_700_000_001L))
        .blockingAwait();

    verify(datastreamCodec)
        .writeSignalProxySync(
            socket.getOutputStream(),
            "BufferSyncer",
            "",
            "requestSetMarkerLine",
            List.of(
                new QuasselCoreDatastreamCodec.UserTypeValue("BufferId", 11),
                new QuasselCoreDatastreamCodec.UserTypeValue("MsgId", 100)));
    verify(datastreamCodec)
        .writeSignalProxySync(
            socket.getOutputStream(),
            "BufferSyncer",
            "",
            "requestSetLastSeenMsg",
            List.of(
                new QuasselCoreDatastreamCodec.UserTypeValue("BufferId", 11),
                new QuasselCoreDatastreamCodec.UserTypeValue("MsgId", 100)));
  }

  @Test
  void sendReadMarkerFallsBackToMarkreadRawWhenNoAnchorExists() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec =
        org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue chan =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#ircafe");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of(11, chan)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                "Network".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "1".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "sync()".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Map.of("capsEnabled", List.of("read-marker")))));
    long readMarkerReadyDeadline = System.currentTimeMillis() + 2_000L;
    while (!service.isReadMarkerAvailable("quassel")
        && System.currentTimeMillis() < readMarkerReadyDeadline) {
      Thread.sleep(10L);
    }

    service
        .sendReadMarker("quassel", "#ircafe", java.time.Instant.ofEpochSecond(1_700_000_001L))
        .blockingAwait();

    @SuppressWarnings({"rawtypes", "unchecked"})
    ArgumentCaptor<List<Object>> paramsCaptor =
        (ArgumentCaptor) ArgumentCaptor.forClass(List.class);
    verify(datastreamCodec)
        .writeSignalProxyRpcCall(
            any(OutputStream.class), any(String.class), paramsCaptor.capture());
    List<Object> params = paramsCaptor.getValue();
    assertEquals(2, params.size());
    assertEquals(chan, params.get(0));
    assertTrue(
        Objects.toString(params.get(1), "").startsWith("/QUOTE MARKREAD #ircafe timestamp="));
  }

  @Test
  void networkCapabilitySnapshotControlsAdvancedIrcv3Availability() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of()));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                "Network".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "1".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "sync()".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Map.of("capsEnabled", List.of("batch")))));
    events.awaitCount(5);

    assertFalse(service.isDraftReplyAvailable("quassel"));
    assertFalse(service.isTypingAvailable("quassel"));
    assertFalse(service.isReadMarkerAvailable("quassel"));
    assertEquals(
        "message-tags not negotiated in Quassel backend network state",
        service.typingAvailabilityReason("quassel"));
  }

  @Test
  void monitorAvailabilityAndLimitAreReadFromNetworkState() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of()));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                "NetworkInfo".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "1".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "sync()".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Map.of("networkName", "libera", "supportsMonitor", true, "monitorLimit", 250))));

    long deadline = System.currentTimeMillis() + 2_000L;
    while (!service.isMonitorAvailable("quassel") && System.currentTimeMillis() < deadline) {
      Thread.sleep(10L);
    }
    assertTrue(service.isMonitorAvailable("quassel"));
    assertEquals(250, service.negotiatedMonitorLimit("quassel"));
  }

  @Test
  void quasselNetworkListReflectsObservedNetworkInfoState() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1, 2), Map.of()));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                "NetworkInfo".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "2".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "sync()".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Map.of(
                    "networkName",
                    "libera",
                    "isConnected",
                    true,
                    "identity",
                    7,
                    "ServerList",
                    List.of(Map.of("server", "irc.libera.chat", "port", 6697, "useSSL", true))))));

    long deadline = System.currentTimeMillis() + 2_000L;
    List<QuasselCoreControlPort.QuasselCoreNetworkSummary> networks = List.of();
    while (System.currentTimeMillis() < deadline) {
      networks = service.quasselCoreNetworks("quassel");
      if (networks.stream().anyMatch(n -> n.networkId() == 2 && "libera".equals(n.networkName()))) {
        break;
      }
      Thread.sleep(10L);
    }

    QuasselCoreControlPort.QuasselCoreNetworkSummary libera =
        networks.stream().filter(n -> n.networkId() == 2).findFirst().orElseThrow();
    assertEquals("libera", libera.networkName());
    assertTrue(libera.connected());
    assertEquals(7, libera.identityId());
    assertEquals("irc.libera.chat", libera.serverHost());
    assertEquals(6697, libera.serverPort());
    assertTrue(libera.useTls());
  }

  @Test
  void nativeNetworkStateObservesMembershipAndCapabilitiesBeforeNickExactlyOnce() throws Exception {
    ServerCatalog catalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe probe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake handshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec codec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    var channel = new QuasselCoreDatastreamCodec.BufferInfoValue(10, 1, 2, -1, "#sync");
    when(catalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(probe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(handshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of(10, channel)));
    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(catalog, connector, probe, handshake, codec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    var snapshots = service.quasselCoreNetworkEvents().test();
    try {
      connectAndAwaitEstablishedSession(service, events);
      int snapshotBaseline = snapshots.values().size();
      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_INIT_DATA,
                  "Network",
                  "1",
                  Map.of(
                      "networkName",
                      "Sync",
                      "isConnected",
                      true,
                      "myNick",
                      "synced-nick",
                      "capsEnabled",
                      List.of("message-tags")))));
      socket.writeInbound(
          encodeRpcCall(
              codec,
              "2displayStatusMsg(QString,QString)",
              List.of("", "network-sync-order-complete")));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ServerResponseLine line
                  && line.message().contains("network-sync-order-complete"));

      List<String> observationOrder =
          events.values().stream()
              .map(ServerIrcEvent::event)
              .filter(
                  event ->
                      event instanceof IrcEvent.JoinedChannel
                          || event instanceof IrcEvent.Ircv3CapabilityChanged
                          || event instanceof IrcEvent.NickChanged)
              .map(
                  event -> {
                    if (event instanceof IrcEvent.JoinedChannel joined)
                      return "join:" + joined.channel();
                    if (event instanceof IrcEvent.Ircv3CapabilityChanged cap)
                      return "cap:" + cap.capability();
                    return "nick:" + ((IrcEvent.NickChanged) event).newNick();
                  })
              .toList();
      assertEquals(List.of("join:#sync", "cap:message-tags", "nick:synced-nick"), observationOrder);
      assertTrue(service.isMessageTagsAvailable("quassel"));
      assertEquals("synced-nick", service.currentNick("quassel").orElseThrow());
      assertEquals(
          List.of(
              "observe-known-network",
              "observe-known-network",
              "observe-network-state",
              "observe-known-network",
              "observe-known-network",
              "observe-network-state"),
          snapshots.values().subList(snapshotBaseline, snapshots.values().size()).stream()
              .map(QuasselCoreControlPort.QuasselCoreNetworkSnapshotEvent::source)
              .toList());
    } finally {
      service.shutdownNow();
      snapshots.cancel();
      events.cancel();
    }
  }

  @Test
  void nativeNetworkInfoAndUnknownSyncKeepDistinctNestedStateAndNickRules() throws Exception {
    ServerCatalog catalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe probe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake handshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec codec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    when(catalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(probe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(handshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of()));
    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(catalog, connector, probe, handshake, codec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    try {
      connectAndAwaitEstablishedSession(service, events);
      String initialNick = service.currentNick("quassel").orElseThrow();
      var wrapped =
          new QuasselCoreDatastreamCodec.UserTypeValue(
              "NetworkInfo",
              Map.of(
                  "networkId",
                  2,
                  "networkName",
                  "Wrapped",
                  "myNick",
                  "ignored-wrapped-nick",
                  "capsEnabled",
                  List.of("message-tags")));
      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_INIT_DATA,
                  "NetworkInfo",
                  "1",
                  Map.of("networkName", "Direct", "myNick", "ignored-direct-nick"),
                  List.of(wrapped))));
      socket.writeInbound(
          encodeRpcCall(
              codec, "2displayStatusMsg(QString,QString)", List.of("", "network-info-complete")));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ServerResponseLine line
                  && line.message().contains("network-info-complete"));
      assertEquals(
          List.of(1),
          service.quasselCoreNetworks("quassel").stream()
              .map(QuasselCoreControlPort.QuasselCoreNetworkSummary::networkId)
              .toList());
      assertEquals("Direct", service.quasselCoreNetworks("quassel").getFirst().networkName());
      assertFalse(service.isMessageTagsAvailable("quassel"));
      assertEquals(initialNick, service.currentNick("quassel").orElseThrow());

      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                  "CustomNetworkState",
                  "global",
                  "sync",
                  List.of(wrapped))));
      socket.writeInbound(
          encodeRpcCall(
              codec,
              "2displayStatusMsg(QString,QString)",
              List.of("", "network-fallback-complete")));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ServerResponseLine line
                  && line.message().contains("network-fallback-complete"));
      assertEquals(
          "Wrapped",
          service.quasselCoreNetworks("quassel").stream()
              .filter(network -> network.networkId() == 2)
              .findFirst()
              .orElseThrow()
              .networkName());
      assertTrue(service.isMessageTagsAvailable("quassel"));
      assertEquals(initialNick, service.currentNick("quassel").orElseThrow());
      assertFalse(
          events.values().stream()
              .map(ServerIrcEvent::event)
              .anyMatch(event -> event instanceof IrcEvent.NickChanged));
    } finally {
      service.shutdownNow();
      events.cancel();
    }
  }

  @Test
  void scalarNetworkSyncUpdatesConnectionStateNickAndNetworkName() throws Exception {
    ServerCatalog catalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe probe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake handshake = mock(QuasselCoreAuthHandshake.class);
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    when(catalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(probe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(handshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of()));
    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            catalog, connector, probe, handshake, new QuasselCoreDatastreamCodec());
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    try {
      connectAndAwaitEstablishedSession(service, events);
      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                  "Network",
                  "1",
                  "sync()",
                  Map.of("isConnected", false, "networkName", "local"))));
      awaitCondition(
          () ->
              service.quasselCoreNetworks("quassel").stream()
                  .anyMatch(n -> "local".equals(n.networkName())));
      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                  "Network",
                  "1",
                  "setConnected",
                  true)));
      awaitCondition(() -> service.quasselCoreNetworks("quassel").getFirst().connected());
      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                  "Network",
                  "1",
                  "setConnectionState",
                  3)));
      awaitCondition(
          () ->
              Integer.valueOf(3)
                  .equals(
                      service
                          .quasselCoreNetworks("quassel")
                          .getFirst()
                          .rawState()
                          .get("connectionState")));
      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                  "Network",
                  "1",
                  "setMyNick",
                  "actual-nick")));
      awaitCondition(() -> "actual-nick".equals(service.currentNick("quassel").orElse("")));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.NickChanged changed
                  && "actual-nick".equals(changed.newNick()));
      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                  "Network",
                  "1",
                  "setConnected",
                  false)));
      awaitCondition(() -> !service.quasselCoreNetworks("quassel").getFirst().connected());
      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                  "Network",
                  "1",
                  "setNetworkName",
                  "renamed")));
      awaitCondition(
          () -> "renamed".equals(service.quasselCoreNetworks("quassel").getFirst().networkName()));
      assertEquals(
          "renamed",
          service.quasselCoreNetworks("quassel").getFirst().rawState().get("networkName"));
    } finally {
      events.cancel();
      service.shutdownNow();
    }
  }

  @Test
  void quasselNetworkListReflectsUnknownNetworkSyncClassState() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", -1, List.of(), Map.of()));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                "NetworkConfig".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "global".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "sync()".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Map.of(
                    "networkId",
                    9,
                    "networkName",
                    "libera",
                    "ServerList",
                    List.of(Map.of("server", "irc.libera.chat", "port", 6697, "useSSL", true))))));

    long deadline = System.currentTimeMillis() + 2_000L;
    List<QuasselCoreControlPort.QuasselCoreNetworkSummary> networks = List.of();
    while (System.currentTimeMillis() < deadline) {
      networks = service.quasselCoreNetworks("quassel");
      if (networks.stream().anyMatch(n -> n.networkId() == 9 && "libera".equals(n.networkName()))) {
        break;
      }
      Thread.sleep(10L);
    }

    QuasselCoreControlPort.QuasselCoreNetworkSummary libera =
        networks.stream().filter(n -> n.networkId() == 9).findFirst().orElseThrow();
    assertEquals("libera", libera.networkName());
    assertEquals("irc.libera.chat", libera.serverHost());
    assertEquals(6697, libera.serverPort());
    assertTrue(libera.useTls());
  }

  @Test
  void quasselNetworkListReflectsFlatNetworkInitDataState() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 5, List.of(5), Map.of()));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_INIT_DATA,
                "Network".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "5".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "NetworkName".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "libera",
                "identityId".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                1,
                "ServerList".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                List.of(Map.of("Host", "irc.libera.chat", "Port", 6697, "UseSSL", true)),
                "UseAutoReconnect".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                true,
                "AutoReconnectInterval".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                60,
                "AutoReconnectRetries".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                20)));

    long deadline = System.currentTimeMillis() + 2_000L;
    List<QuasselCoreControlPort.QuasselCoreNetworkSummary> networks = List.of();
    while (System.currentTimeMillis() < deadline) {
      networks = service.quasselCoreNetworks("quassel");
      if (networks.stream().anyMatch(n -> n.networkId() == 5 && "libera".equals(n.networkName()))) {
        break;
      }
      Thread.sleep(10L);
    }

    QuasselCoreControlPort.QuasselCoreNetworkSummary libera =
        networks.stream().filter(n -> n.networkId() == 5).findFirst().orElseThrow();
    assertEquals("libera", libera.networkName());
    assertEquals(1, libera.identityId());
    assertEquals("irc.libera.chat", libera.serverHost());
    assertEquals(6697, libera.serverPort());
    assertTrue(libera.useTls());
  }

  @Test
  void quasselNetworkConnectAndDisconnectUseNetworkRpcCalls() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec =
        org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of()));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                "NetworkInfo".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "1".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "sync()".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Map.of("networkName", "libera"))));

    long deadline = System.currentTimeMillis() + 2_000L;
    while (System.currentTimeMillis() < deadline
        && service.quasselCoreNetworks("quassel").stream()
            .noneMatch(n -> n.networkId() == 1 && "libera".equals(n.networkName()))) {
      Thread.sleep(10L);
    }

    service.quasselCoreConnectNetwork("quassel", "libera").blockingAwait();
    service.quasselCoreDisconnectNetwork("quassel", "1").blockingAwait();

    @SuppressWarnings({"rawtypes", "unchecked"})
    ArgumentCaptor<List<Object>> connectParamsCaptor =
        (ArgumentCaptor) ArgumentCaptor.forClass(List.class);
    verify(datastreamCodec)
        .writeSignalProxySync(
            eq(socket.getOutputStream()),
            eq("Network"),
            eq("1"),
            eq("requestConnect"),
            connectParamsCaptor.capture());
    List<Object> connectParams = connectParamsCaptor.getValue();
    assertTrue(connectParams.isEmpty());

    @SuppressWarnings({"rawtypes", "unchecked"})
    ArgumentCaptor<List<Object>> disconnectParamsCaptor =
        (ArgumentCaptor) ArgumentCaptor.forClass(List.class);
    verify(datastreamCodec)
        .writeSignalProxySync(
            eq(socket.getOutputStream()),
            eq("Network"),
            eq("1"),
            eq("requestDisconnect"),
            disconnectParamsCaptor.capture());
    List<Object> disconnectParams = disconnectParamsCaptor.getValue();
    assertTrue(disconnectParams.isEmpty());
  }

  @Test
  void failedNetworkWritesDoNotPublishOrRememberOptimisticChanges() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec codec = org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(authHandshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of()));
    IOException failure = new IOException("network write failed");
    org.mockito.Mockito.doThrow(failure)
        .when(codec)
        .writeSignalProxyRpcCall(any(), eq("2createNetwork(NetworkInfo,QStringList)"), any());
    org.mockito.Mockito.doThrow(failure)
        .when(codec)
        .writeSignalProxyRpcCall(any(), eq("2removeNetwork(NetworkId)"), any());
    org.mockito.Mockito.doThrow(failure)
        .when(codec)
        .writeSignalProxySync(any(), eq("Network"), eq("1"), eq("requestSetNetworkInfo"), any());
    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, codec);
    var events = service.events().test();
    var snapshots = service.quasselCoreNetworkEvents().test();
    try {
      connectAndAwaitEstablishedSession(service, events);
      socket.writeInbound(
          encodeRpcCall(
              codec, "2displayStatusMsg(QString,QString)", List.of("", "network-write-baseline")));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ServerResponseLine line
                  && line.message().contains("network-write-baseline"));
      var before = service.quasselCoreNetworks("quassel");
      int snapshotsBefore = snapshots.values().size();
      var create =
          new QuasselCoreControlPort.QuasselCoreNetworkCreateRequest(
              "FailedCreate", "irc.create.test", 6667, false, "", true, 42, List.of("#ircafe"));
      var update =
          new QuasselCoreControlPort.QuasselCoreNetworkUpdateRequest(
              "FailedRename", "irc.update.test", 6667, false, "", true, 42, true);
      service
          .quasselCoreCreateNetwork("quassel", create)
          .test()
          .awaitDone(2, TimeUnit.SECONDS)
          .assertError(failure);
      service
          .quasselCoreUpdateNetwork("quassel", "1", update)
          .test()
          .awaitDone(2, TimeUnit.SECONDS)
          .assertError(failure);
      service
          .quasselCoreRemoveNetwork("quassel", "1")
          .test()
          .awaitDone(2, TimeUnit.SECONDS)
          .assertError(failure);
      assertEquals(before, service.quasselCoreNetworks("quassel"));
      assertEquals(snapshotsBefore, snapshots.values().size());
      verify(codec, times(1))
          .writeSignalProxyRpcCall(any(), eq("2createNetwork(NetworkInfo,QStringList)"), any());
      verify(codec, org.mockito.Mockito.never())
          .writeSignalProxyRpcCall(any(), eq("2createNetwork(NetworkInfo)"), any());

      socket.writeInbound(encodeRpcCall(codec, "2networkCreated(NetworkId)", List.of(2)));
      socket.writeInbound(
          encodeRpcCall(
              codec, "2displayStatusMsg(QString,QString)", List.of("", "network-write-observed")));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ServerResponseLine line
                  && line.message().contains("network-write-observed"));
      assertEquals(
          "network-2",
          service.quasselCoreNetworks("quassel").stream()
              .filter(network -> network.networkId() == 2)
              .findFirst()
              .orElseThrow()
              .networkName());
      org.mockito.Mockito.doCallRealMethod()
          .when(codec)
          .writeSignalProxySync(any(), eq("Network"), eq("1"), eq("requestSetNetworkInfo"), any());
      service.quasselCoreUpdateNetwork("quassel", "1", update).blockingAwait();
      assertEquals(
          "FailedRename",
          service.quasselCoreNetworks("quassel").stream()
              .filter(network -> network.networkId() == 1)
              .findFirst()
              .orElseThrow()
              .networkName());
      org.mockito.Mockito.doCallRealMethod()
          .when(codec)
          .writeSignalProxyRpcCall(any(), eq("2removeNetwork(NetworkId)"), any());
      service.quasselCoreRemoveNetwork("quassel", "1").blockingAwait();
      assertTrue(
          service.quasselCoreNetworks("quassel").stream()
              .noneMatch(network -> network.networkId() == 1));
    } finally {
      service.shutdownNow();
      snapshots.cancel();
      events.cancel();
    }
  }

  @Test
  void quasselCreateAndRemoveNetworkUseRpcCalls() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec =
        org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of()));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                "NetworkInfo".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "1".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "sync()".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Map.of("networkName", "existing", "identity", 42))));
    long deadline = System.currentTimeMillis() + 2_000L;
    while (System.currentTimeMillis() < deadline
        && service.quasselCoreNetworks("quassel").stream()
            .noneMatch(n -> n.networkId() == 1 && n.identityId() == 42)) {
      Thread.sleep(10L);
    }

    QuasselCoreControlPort.QuasselCoreNetworkCreateRequest createRequest =
        new QuasselCoreControlPort.QuasselCoreNetworkCreateRequest(
            "libera", "irc.libera.chat", 6697, true, "", true, null, List.of("#ircafe"));
    QuasselCoreControlPort.QuasselCoreNetworkUpdateRequest updateRequest =
        new QuasselCoreControlPort.QuasselCoreNetworkUpdateRequest(
            "", "irc2.libera.chat", 6667, false, "", true, null, null);
    service.quasselCoreCreateNetwork("quassel", createRequest).blockingAwait();
    service.quasselCoreUpdateNetwork("quassel", "1", updateRequest).blockingAwait();
    service.quasselCoreRemoveNetwork("quassel", "1").blockingAwait();

    @SuppressWarnings({"rawtypes", "unchecked"})
    ArgumentCaptor<List<Object>> createParamsCaptor =
        (ArgumentCaptor) ArgumentCaptor.forClass(List.class);
    verify(datastreamCodec)
        .writeSignalProxyRpcCall(
            eq(socket.getOutputStream()),
            eq("2createNetwork(NetworkInfo,QStringList)"),
            createParamsCaptor.capture());
    List<Object> createParams = createParamsCaptor.getValue();
    assertEquals(2, createParams.size());
    QuasselCoreDatastreamCodec.UserTypeValue networkInfo =
        assertInstanceOf(QuasselCoreDatastreamCodec.UserTypeValue.class, createParams.get(0));
    assertEquals("NetworkInfo", networkInfo.typeName());
    @SuppressWarnings("unchecked")
    Map<String, Object> infoMap = (Map<String, Object>) networkInfo.value();
    assertEquals("libera", infoMap.get("networkName"));
    QuasselCoreDatastreamCodec.UserTypeValue createIdentityValue =
        assertInstanceOf(QuasselCoreDatastreamCodec.UserTypeValue.class, infoMap.get("Identity"));
    assertEquals("IdentityId", createIdentityValue.typeName());
    assertEquals(42, ((Number) createIdentityValue.value()).intValue());
    assertEquals(42, ((Number) infoMap.get("identityId")).intValue());
    assertEquals(42, ((Number) infoMap.get("identity")).intValue());

    @SuppressWarnings({"rawtypes", "unchecked"})
    ArgumentCaptor<List<Object>> updateParamsCaptor =
        (ArgumentCaptor) ArgumentCaptor.forClass(List.class);
    verify(datastreamCodec)
        .writeSignalProxySync(
            eq(socket.getOutputStream()),
            eq("Network"),
            eq("1"),
            eq("requestSetNetworkInfo"),
            updateParamsCaptor.capture());
    List<Object> updateParams = updateParamsCaptor.getValue();
    assertEquals(1, updateParams.size());
    QuasselCoreDatastreamCodec.UserTypeValue updateNetworkInfo =
        assertInstanceOf(QuasselCoreDatastreamCodec.UserTypeValue.class, updateParams.get(0));
    assertEquals("NetworkInfo", updateNetworkInfo.typeName());
    @SuppressWarnings("unchecked")
    Map<String, Object> updatedInfoMap = (Map<String, Object>) updateNetworkInfo.value();
    assertEquals("existing", updatedInfoMap.get("NetworkName"));
    @SuppressWarnings("unchecked")
    List<Object> serverList = (List<Object>) updatedInfoMap.get("ServerList");
    QuasselCoreDatastreamCodec.UserTypeValue serverEntry =
        assertInstanceOf(QuasselCoreDatastreamCodec.UserTypeValue.class, serverList.get(0));
    assertEquals("Network::Server", serverEntry.typeName());
    @SuppressWarnings("unchecked")
    Map<String, Object> serverEntryMap = (Map<String, Object>) serverEntry.value();
    assertEquals("irc2.libera.chat", serverEntryMap.get("Host"));
    assertEquals(6667, ((Number) serverEntryMap.get("Port")).intValue());
    assertEquals(false, serverEntryMap.get("UseSSL"));

    @SuppressWarnings({"rawtypes", "unchecked"})
    ArgumentCaptor<List<Object>> removeParamsCaptor =
        (ArgumentCaptor) ArgumentCaptor.forClass(List.class);
    verify(datastreamCodec)
        .writeSignalProxyRpcCall(
            eq(socket.getOutputStream()),
            eq("2removeNetwork(NetworkId)"),
            removeParamsCaptor.capture());
    List<Object> removeParams = removeParamsCaptor.getValue();
    assertEquals(1, removeParams.size());
    QuasselCoreDatastreamCodec.UserTypeValue removeNetworkId =
        assertInstanceOf(QuasselCoreDatastreamCodec.UserTypeValue.class, removeParams.get(0));
    assertEquals("NetworkId", removeNetworkId.typeName());
    assertEquals(1, ((Number) removeNetworkId.value()).intValue());
  }

  @ParameterizedTest
  @CsvSource({"update, 1, 0", "fallback, 2, 1"})
  void quasselConnectWaitsForCoreConfirmedIdentityRepair(
      String repairStage, int expectedInitRequests, int expectedCreates) throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec codec = org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult(
                "quassel",
                1,
                List.of(1),
                Map.of(),
                Map.of(
                    7,
                    Map.of(
                        "identityId", 7, "identityName", "quassel", "nicks", List.of("quassel")))));
    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, codec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);
    verify(codec, org.mockito.Mockito.timeout(500L))
        .writeSignalProxyInitRequest(socket.getOutputStream(), "Network", "1", List.of());
    org.mockito.Mockito.clearInvocations(codec);

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                "NetworkInfo".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "1".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "sync()".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Map.of(
                    "networkName",
                    "broken",
                    "identity",
                    0,
                    "ServerList",
                    List.of(Map.of("Host", "irc.example.net", "Port", 6667))))));
    socket.writeInbound(
        encodeRpcCall(
            codec, "2displayStatusMsg(QString,QString)", List.of("", "preflight-state-loaded")));
    awaitEvent(
        events,
        event ->
            event instanceof IrcEvent.ServerResponseLine line
                && line.message().contains("preflight-state-loaded"));
    byte[] confirmation =
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                "NetworkInfo".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "1".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "sync()".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Map.of("identity", 7)));

    if ("update".equals(repairStage)) {
      org.mockito.Mockito.doAnswer(
              invocation -> {
                Object result = invocation.callRealMethod();
                socket.writeInbound(confirmation);
                return result;
              })
          .when(codec)
          .writeSignalProxySync(
              eq(socket.getOutputStream()),
              eq("Network"),
              eq("1"),
              eq("requestSetNetworkInfo"),
              any());
    } else {
      org.mockito.Mockito.doAnswer(
              invocation -> {
                Object result = invocation.callRealMethod();
                socket.writeInbound(confirmation);
                return result;
              })
          .when(codec)
          .writeSignalProxyRpcCall(
              eq(socket.getOutputStream()), eq("2createNetwork(NetworkInfo,QStringList)"), any());
    }

    service
        .quasselCoreConnectNetwork("quassel", "1")
        .test()
        .awaitDone(8, TimeUnit.SECONDS)
        .assertComplete();
    assertEquals(7, service.quasselCoreNetworks("quassel").getFirst().identityId());
    var order = org.mockito.Mockito.inOrder(codec);
    order
        .verify(codec)
        .writeSignalProxySync(
            eq(socket.getOutputStream()),
            eq("Network"),
            eq("1"),
            eq("requestSetNetworkInfo"),
            any());
    order
        .verify(codec)
        .writeSignalProxyInitRequest(socket.getOutputStream(), "Network", "1", List.of());
    if (expectedCreates > 0) {
      order
          .verify(codec)
          .writeSignalProxyRpcCall(
              eq(socket.getOutputStream()), eq("2createNetwork(NetworkInfo,QStringList)"), any());
      order
          .verify(codec)
          .writeSignalProxyInitRequest(socket.getOutputStream(), "Network", "1", List.of());
    }
    order
        .verify(codec)
        .writeSignalProxySync(
            eq(socket.getOutputStream()),
            eq("Network"),
            eq("1"),
            eq("requestConnect"),
            eq(List.of()));
    verify(codec, times(expectedInitRequests))
        .writeSignalProxyInitRequest(socket.getOutputStream(), "Network", "1", List.of());
    verify(codec, times(expectedCreates))
        .writeSignalProxyRpcCall(
            eq(socket.getOutputStream()), eq("2createNetwork(NetworkInfo,QStringList)"), any());
    service.disconnect("quassel").blockingAwait();
  }

  @Test
  void quasselConnectSkipsConnectWhenIdentityRepairIsNotConfirmedByCore() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec =
        org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of()));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                "NetworkInfo".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "1".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "sync()".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Map.of(
                    "networkName",
                    "broken",
                    "identity",
                    0,
                    "ServerList",
                    List.of(
                        new QuasselCoreDatastreamCodec.UserTypeValue(
                            "Network::Server",
                            Map.of("Host", "irc.example.net", "Port", 6667, "UseSSL", false)))))));
    long deadline = System.currentTimeMillis() + 2_000L;
    while (System.currentTimeMillis() < deadline
        && service.quasselCoreNetworks("quassel").stream().noneMatch(n -> n.networkId() == 1)) {
      Thread.sleep(10L);
    }

    service.quasselCoreConnectNetwork("quassel", "1").blockingAwait();

    @SuppressWarnings({"rawtypes", "unchecked"})
    ArgumentCaptor<List<Object>> updateParamsCaptor =
        (ArgumentCaptor) ArgumentCaptor.forClass(List.class);
    verify(datastreamCodec)
        .writeSignalProxySync(
            eq(socket.getOutputStream()),
            eq("Network"),
            eq("1"),
            eq("requestSetNetworkInfo"),
            updateParamsCaptor.capture());
    List<Object> updateParams = updateParamsCaptor.getValue();
    assertEquals(1, updateParams.size());
    QuasselCoreDatastreamCodec.UserTypeValue updateNetworkInfo =
        assertInstanceOf(QuasselCoreDatastreamCodec.UserTypeValue.class, updateParams.get(0));
    assertEquals("NetworkInfo", updateNetworkInfo.typeName());
    @SuppressWarnings("unchecked")
    Map<String, Object> updatedInfoMap = (Map<String, Object>) updateNetworkInfo.value();
    QuasselCoreDatastreamCodec.UserTypeValue updateIdentityValue =
        assertInstanceOf(
            QuasselCoreDatastreamCodec.UserTypeValue.class, updatedInfoMap.get("Identity"));
    assertEquals("IdentityId", updateIdentityValue.typeName());
    assertEquals(1, ((Number) updateIdentityValue.value()).intValue());
    assertEquals(1, ((Number) updatedInfoMap.get("IdentityId")).intValue());
    assertEquals(1, ((Number) updatedInfoMap.get("identity")).intValue());

    verify(datastreamCodec, times(0))
        .writeSignalProxySync(
            eq(socket.getOutputStream()), eq("Network"), eq("1"), eq("requestConnect"), any());
  }

  @Test
  void quasselConnectRequestsInitStateWhenNetworkSnapshotMissing() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec =
        org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult(
                "quassel",
                5,
                List.of(5),
                Map.of(),
                Map.of(
                    1,
                    Map.of(
                        "identityId", 1, "identityName", "quassel", "nicks", List.of("quassel")))));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    verify(datastreamCodec, org.mockito.Mockito.timeout(ASYNC_WAIT_LIMIT_MS))
        .writeSignalProxyInitRequest(socket.getOutputStream(), "BufferSyncer", "", List.of());
    verify(datastreamCodec, org.mockito.Mockito.timeout(ASYNC_WAIT_LIMIT_MS))
        .writeSignalProxyInitRequest(socket.getOutputStream(), "Network", "5", List.of());
    org.mockito.Mockito.clearInvocations(datastreamCodec);

    TestObserver<Void> connect = service.quasselCoreConnectNetwork("quassel", "5").test();

    verify(datastreamCodec, org.mockito.Mockito.timeout(ASYNC_WAIT_LIMIT_MS))
        .writeSignalProxyInitRequest(
            eq(socket.getOutputStream()), eq("Network"), eq("5"), eq(List.of()));
    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                "NetworkInfo".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "5".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "sync()".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Map.of(
                    "networkName",
                    "libera",
                    "identity",
                    1,
                    "ServerList",
                    List.of(Map.of("server", "irc.libera.chat", "port", 6697))))));
    connect.awaitDone(ASYNC_WAIT_LIMIT_MS, TimeUnit.MILLISECONDS).assertComplete();

    verify(datastreamCodec)
        .writeSignalProxyInitRequest(
            eq(socket.getOutputStream()), eq("Network"), eq("5"), eq(List.of()));
    verify(datastreamCodec)
        .writeSignalProxySync(
            eq(socket.getOutputStream()), eq("Network"), eq("5"), eq("requestConnect"), any());
    service.disconnect("quassel").blockingAwait();
  }

  @Test
  void createNetworkUsesSessionInitIdentityWithoutCreateIdentityBootstrap() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec =
        org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult(
                "quassel",
                -1,
                List.of(),
                Map.of(),
                Map.of(1, Map.of("identityId", 1, "identityName", "quassel-user"))));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    QuasselCoreControlPort.QuasselCoreNetworkCreateRequest createRequest =
        new QuasselCoreControlPort.QuasselCoreNetworkCreateRequest(
            "libera", "irc.libera.chat", 6697, true, "", true, null, List.of("#ircafe"));
    service.quasselCoreCreateNetwork("quassel", createRequest).blockingAwait();

    @SuppressWarnings({"rawtypes", "unchecked"})
    ArgumentCaptor<List<Object>> createParamsCaptor =
        (ArgumentCaptor) ArgumentCaptor.forClass(List.class);
    verify(datastreamCodec)
        .writeSignalProxyRpcCall(
            eq(socket.getOutputStream()),
            eq("2createNetwork(NetworkInfo,QStringList)"),
            createParamsCaptor.capture());
    List<Object> createParams = createParamsCaptor.getValue();
    QuasselCoreDatastreamCodec.UserTypeValue networkInfo =
        assertInstanceOf(QuasselCoreDatastreamCodec.UserTypeValue.class, createParams.get(0));
    @SuppressWarnings("unchecked")
    Map<String, Object> infoMap = (Map<String, Object>) networkInfo.value();
    QuasselCoreDatastreamCodec.UserTypeValue createIdentityValue =
        assertInstanceOf(QuasselCoreDatastreamCodec.UserTypeValue.class, infoMap.get("Identity"));
    assertEquals("IdentityId", createIdentityValue.typeName());
    assertEquals(1, ((Number) createIdentityValue.value()).intValue());
    assertEquals(1, ((Number) infoMap.get("identityId")).intValue());
    assertEquals(1, ((Number) infoMap.get("identity")).intValue());

    verify(datastreamCodec, times(0))
        .writeSignalProxyRpcCall(
            eq(socket.getOutputStream()), eq("2createIdentity(Identity,QVariantMap)"), any());
  }

  @Test
  void createNetworkBootstrapsIdentityAndUsesCoreObservedIdentityId() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec codec = org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", -1, List.of(), Map.of(), Map.of()));
    byte[] identityCreated =
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_RPC_CALL,
                "2identityCreated(Identity)".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                new QuasselCoreDatastreamCodec.UserTypeValue(
                    "Identity",
                    Map.of(
                        "identityId", 7, "identityName", "created", "nicks", List.of("quassel")))));
    CountDownLatch identitySent = new CountDownLatch(1);
    org.mockito.Mockito.doAnswer(
            invocation -> {
              Object result = invocation.callRealMethod();
              identitySent.countDown();
              return result;
            })
        .when(codec)
        .writeSignalProxyRpcCall(
            eq(socket.getOutputStream()), eq("2createIdentity(Identity,QVariantMap)"), any());
    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, codec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    try {
      connectAndAwaitEstablishedSession(service, events);
      TestObserver<Void> create =
          service
              .quasselCoreCreateNetwork(
                  "quassel",
                  new QuasselCoreControlPort.QuasselCoreNetworkCreateRequest(
                      "libera", "irc.libera.chat", 6697, true, "", true, null, List.of("#ircafe")))
              .test();
      assertTrue(identitySent.await(3, TimeUnit.SECONDS));
      socket.writeInbound(identityCreated);
      create.awaitDone(5, TimeUnit.SECONDS).assertComplete();
      @SuppressWarnings({"rawtypes", "unchecked"})
      ArgumentCaptor<List<Object>> identityParams =
          (ArgumentCaptor) ArgumentCaptor.forClass(List.class);
      @SuppressWarnings({"rawtypes", "unchecked"})
      ArgumentCaptor<List<Object>> networkParams =
          (ArgumentCaptor) ArgumentCaptor.forClass(List.class);
      var order = org.mockito.Mockito.inOrder(codec);
      order
          .verify(codec)
          .writeSignalProxyRpcCall(
              eq(socket.getOutputStream()),
              eq("2createIdentity(Identity,QVariantMap)"),
              identityParams.capture());
      order
          .verify(codec)
          .writeSignalProxyRpcCall(
              eq(socket.getOutputStream()),
              eq("2createNetwork(NetworkInfo,QStringList)"),
              networkParams.capture());
      var identity =
          assertInstanceOf(
              QuasselCoreDatastreamCodec.UserTypeValue.class, identityParams.getValue().getFirst());
      assertEquals("Identity", identity.typeName());
      var identityMap = assertInstanceOf(Map.class, identity.value());
      assertEquals(-1, identityMap.get("identityId"));
      assertEquals(List.of(server.nick()), identityMap.get("nicks"));
      assertEquals(Map.of(), identityParams.getValue().get(1));
      var network =
          assertInstanceOf(
              QuasselCoreDatastreamCodec.UserTypeValue.class, networkParams.getValue().getFirst());
      assertEquals("NetworkInfo", network.typeName());
      var info = assertInstanceOf(Map.class, network.value());
      assertEquals(
          new QuasselCoreDatastreamCodec.UserTypeValue("IdentityId", 7), info.get("Identity"));
      assertEquals(List.of("#ircafe"), networkParams.getValue().get(1));
      verify(codec, times(0))
          .writeSignalProxyRpcCall(
              eq(socket.getOutputStream()), eq("2createNetwork(NetworkInfo)"), any());
    } finally {
      service.shutdownNow();
      events.cancel();
    }
  }

  @ParameterizedTest
  @CsvSource({"modern, 0", "legacy, 1", "unconfirmed, 1"})
  void createNetworkUsesCoreConfirmationAndOnlyOneLegacyRetry(
      String confirmationStage, int legacyCalls) throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec codec = org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult(
                "quassel",
                -1,
                List.of(),
                Map.of(),
                Map.of(7, Map.of("identityId", 7, "identityName", "quassel"))));
    CountDownLatch createSent = new CountDownLatch(1);
    byte[] confirmation =
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_RPC_CALL,
                "2networkCreated(NetworkId)".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                new QuasselCoreDatastreamCodec.UserTypeValue("NetworkId", 9)));
    if (!"unconfirmed".equals(confirmationStage)) {
      org.mockito.Mockito.doAnswer(
              invocation -> {
                Object result = invocation.callRealMethod();
                createSent.countDown();
                return result;
              })
          .when(codec)
          .writeSignalProxyRpcCall(
              eq(socket.getOutputStream()),
              eq(
                  "modern".equals(confirmationStage)
                      ? "2createNetwork(NetworkInfo,QStringList)"
                      : "2createNetwork(NetworkInfo)"),
              any());
    }
    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, codec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    try {
      connectAndAwaitEstablishedSession(service, events);
      TestObserver<Void> create =
          service
              .quasselCoreCreateNetwork(
                  "quassel",
                  new QuasselCoreControlPort.QuasselCoreNetworkCreateRequest(
                      "libera", "irc.libera.chat", 6697, true, "", true, null, List.of()))
              .test();
      if (!"unconfirmed".equals(confirmationStage)) {
        assertTrue(createSent.await(3, TimeUnit.SECONDS));
        socket.writeInbound(confirmation);
      }
      create.awaitDone(5, TimeUnit.SECONDS).assertComplete();
      @SuppressWarnings({"rawtypes", "unchecked"})
      ArgumentCaptor<List<Object>> modernParams =
          (ArgumentCaptor) ArgumentCaptor.forClass(List.class);
      verify(codec)
          .writeSignalProxyRpcCall(
              eq(socket.getOutputStream()),
              eq("2createNetwork(NetworkInfo,QStringList)"),
              modernParams.capture());
      assertEquals(2, modernParams.getValue().size());
      assertEquals(List.of(), modernParams.getValue().get(1));
      var info =
          assertInstanceOf(
              Map.class,
              assertInstanceOf(
                      QuasselCoreDatastreamCodec.UserTypeValue.class,
                      modernParams.getValue().getFirst())
                  .value());
      assertEquals(
          new QuasselCoreDatastreamCodec.UserTypeValue("IdentityId", 7), info.get("Identity"));
      @SuppressWarnings({"rawtypes", "unchecked"})
      ArgumentCaptor<List<Object>> legacyParams =
          (ArgumentCaptor) ArgumentCaptor.forClass(List.class);
      verify(codec, times(legacyCalls))
          .writeSignalProxyRpcCall(
              eq(socket.getOutputStream()),
              eq("2createNetwork(NetworkInfo)"),
              legacyParams.capture());
      if (legacyCalls > 0) {
        assertEquals(1, legacyParams.getValue().size());
        assertArrayEquals(
            QuasselCoreDatastreamCodec.encodeSignalProxyPayload(
                List.of(modernParams.getValue().getFirst())),
            QuasselCoreDatastreamCodec.encodeSignalProxyPayload(legacyParams.getValue()));
      }
      if (!"unconfirmed".equals(confirmationStage)) {
        awaitCondition(
            () ->
                service.quasselCoreNetworks("quassel").stream()
                    .anyMatch(
                        n ->
                            n.networkId() == 9
                                && (!"legacy".equals(confirmationStage)
                                    || "libera".equals(n.networkName()))));
      }
      if ("legacy".equals(confirmationStage)) {
        socket.writeInbound(
            encodeSignalProxyFrame(
                List.of(
                    QuasselCoreDatastreamCodec.SIGNAL_PROXY_RPC_CALL,
                    "2networkCreated(NetworkId)".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    new QuasselCoreDatastreamCodec.UserTypeValue("NetworkId", 10))));
        awaitCondition(
            () ->
                service.quasselCoreNetworks("quassel").stream()
                    .anyMatch(n -> n.networkId() == 10 && "network-10".equals(n.networkName())));
      }
      verify(codec, times(0))
          .writeSignalProxyRpcCall(
              eq(socket.getOutputStream()), eq("2createIdentity(Identity,QVariantMap)"), any());
    } finally {
      service.shutdownNow();
      events.cancel();
    }
  }

  @Test
  void networkCreatedRpcUsesPendingCreateRequestNameAsDisplay() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult(
                "quassel",
                1,
                List.of(1),
                Map.of(),
                Map.of(
                    1,
                    Map.of(
                        "identityId", 1, "identityName", "quassel", "nicks", List.of("quassel")))));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    QuasselCoreControlPort.QuasselCoreNetworkCreateRequest createRequest =
        new QuasselCoreControlPort.QuasselCoreNetworkCreateRequest(
            "libera", "irc.libera.chat", 6697, true, "", true, null, List.of("#ircafe"));
    service.quasselCoreCreateNetwork("quassel", createRequest).blockingAwait();

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_RPC_CALL,
                "2networkCreated(NetworkId)".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                new QuasselCoreDatastreamCodec.UserTypeValue("NetworkId", 9))));

    awaitCondition(
        () ->
            service.quasselCoreNetworks("quassel").stream()
                .anyMatch(n -> n.networkId() == 9 && "libera".equalsIgnoreCase(n.networkName())));

    assertTrue(
        service.quasselCoreNetworks("quassel").stream()
            .anyMatch(n -> n.networkId() == 9 && "libera".equalsIgnoreCase(n.networkName())));
  }

  @Test
  void nativeNetworkInfoLifecycleRpcUpdatesSnapshotsFeaturesAndRemoval() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec codec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(authHandshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of()));
    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, codec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    var snapshots = service.quasselCoreNetworkEvents().test();
    try {
      connectAndAwaitEstablishedSession(service, events);
      Map<String, Object> state =
          Map.of(
              "networkId",
              2,
              "networkName",
              "Lifecycle",
              "identity",
              7,
              "isConnected",
              true,
              "isEnabled",
              true,
              "ServerList",
              List.of(Map.of("Host", "irc.lifecycle.test", "Port", 6697, "UseSSL", true)),
              "capsEnabled",
              List.of("message-tags", "draft/multiline=max-lines=3,max-bytes=4096"),
              "monitor",
              "MONITOR=25");
      socket.writeInbound(
          encodeRpcCall(
              codec,
              "2networkCreated(NetworkInfo)",
              List.of(new QuasselCoreDatastreamCodec.UserTypeValue("NetworkInfo", state))));
      socket.writeInbound(
          encodeRpcCall(
              codec, "2displayStatusMsg(QString,QString)", List.of("", "lifecycle-map-created")));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ServerResponseLine line
                  && line.message().contains("lifecycle-map-created"));

      var summary =
          service.quasselCoreNetworks("quassel").stream()
              .filter(network -> network.networkId() == 2)
              .findFirst()
              .orElseThrow();
      assertEquals("Lifecycle", summary.networkName());
      assertEquals(7, summary.identityId());
      assertEquals("irc.lifecycle.test", summary.serverHost());
      assertEquals(6697, summary.serverPort());
      assertTrue(summary.useTls());
      assertTrue(summary.connected());
      assertTrue(service.isMessageTagsAvailable("quassel"));
      assertEquals(4096L, service.negotiatedMultilineMaxBytes("quassel"));
      assertEquals(3, service.negotiatedMultilineMaxLines("quassel"));
      assertEquals(25, service.negotiatedMonitorLimit("quassel"));
      var observed =
          snapshots.values().stream()
              .filter(
                  snapshot ->
                      snapshot.networks().stream().anyMatch(network -> network.networkId() == 2))
              .toList();
      assertEquals(
          List.of("observe-known-network", "observe-network-state"),
          observed.stream()
              .map(QuasselCoreControlPort.QuasselCoreNetworkSnapshotEvent::source)
              .toList());
      assertTrue(
          observed.getFirst().networks().stream()
              .filter(network -> network.networkId() == 2)
              .findFirst()
              .orElseThrow()
              .rawState()
              .isEmpty());
      assertFalse(
          observed.getLast().networks().stream()
              .filter(network -> network.networkId() == 2)
              .findFirst()
              .orElseThrow()
              .rawState()
              .isEmpty());

      socket.writeInbound(
          encodeRpcCall(
              codec,
              "2networkUpdated(QVariantMap)",
              List.of(
                  Map.of(
                      "networkId",
                      2,
                      "networkName",
                      "Renamed",
                      "isConnected",
                      false,
                      "capsEnabled",
                      List.of(),
                      "monitor",
                      false))));
      socket.writeInbound(
          encodeRpcCall(
              codec, "2displayStatusMsg(QString,QString)", List.of("", "lifecycle-map-updated")));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ServerResponseLine line
                  && line.message().contains("lifecycle-map-updated"));
      summary =
          service.quasselCoreNetworks("quassel").stream()
              .filter(network -> network.networkId() == 2)
              .findFirst()
              .orElseThrow();
      assertEquals("Renamed", summary.networkName());
      assertEquals("irc.lifecycle.test", summary.serverHost());
      assertEquals(7, summary.identityId());
      assertFalse(summary.connected());
      assertFalse(service.isMessageTagsAvailable("quassel"));
      assertFalse(service.isMultilineAvailable("quassel"));
      assertFalse(service.isMonitorAvailable("quassel"));
      assertTrue(
          events.values().stream()
              .map(ServerIrcEvent::event)
              .anyMatch(
                  event ->
                      event instanceof IrcEvent.Ircv3CapabilityChanged capability
                          && "message-tags".equals(capability.capability())
                          && !capability.enabled()));

      socket.writeInbound(
          encodeRpcCall(
              codec,
              "2networkDeleted(NetworkInfo)",
              List.of(
                  new QuasselCoreDatastreamCodec.UserTypeValue(
                      "NetworkInfo", Map.of("networkId", 2)))));
      socket.writeInbound(
          encodeRpcCall(
              codec, "2displayStatusMsg(QString,QString)", List.of("", "lifecycle-map-removed")));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ServerResponseLine line
                  && line.message().contains("lifecycle-map-removed"));
      assertEquals(
          List.of(1),
          service.quasselCoreNetworks("quassel").stream()
              .map(QuasselCoreControlPort.QuasselCoreNetworkSummary::networkId)
              .toList());
      assertEquals("forget-known-network", snapshots.values().getLast().source());
      assertEquals(0L, service.negotiatedMultilineMaxBytes("quassel"));
      assertEquals(0, service.negotiatedMonitorLimit("quassel"));
    } finally {
      service.shutdownNow();
      snapshots.cancel();
      events.cancel();
    }
  }

  @Test
  void nestedNativeNetworkLifecycleRpcRemovesAndReobservesIdsInEncounterOrder() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec codec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(authHandshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of()));
    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, codec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    var snapshots = service.quasselCoreNetworkEvents().test();
    try {
      connectAndAwaitEstablishedSession(service, events);
      socket.writeInbound(
          encodeRpcCall(
              codec,
              "2networkAdded(QVariantList)",
              List.of(
                  List.of(
                      new QuasselCoreDatastreamCodec.UserTypeValue("NetworkId", 7),
                      List.of(
                          new QuasselCoreDatastreamCodec.UserTypeValue("NetworkId", 8),
                          -1,
                          "9")))));
      socket.writeInbound(
          encodeRpcCall(
              codec, "2displayStatusMsg(QString,QString)", List.of("", "nested-networks-added")));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ServerResponseLine line
                  && line.message().contains("nested-networks-added"));
      assertEquals(
          List.of(1, 7, 8, 9),
          service.quasselCoreNetworks("quassel").stream()
              .map(QuasselCoreControlPort.QuasselCoreNetworkSummary::networkId)
              .toList());

      socket.writeInbound(
          encodeRpcCall(
              codec,
              "2networkRemoved(QVariantList)",
              List.of(
                  List.of(
                      new QuasselCoreDatastreamCodec.UserTypeValue("NetworkId", 7),
                      List.of(
                          8,
                          new QuasselCoreDatastreamCodec.UserTypeValue(
                              "NetworkInfo", Map.of("networkId", 9)))))));
      socket.writeInbound(
          encodeRpcCall(
              codec, "2displayStatusMsg(QString,QString)", List.of("", "nested-networks-removed")));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ServerResponseLine line
                  && line.message().contains("nested-networks-removed"));
      var removals =
          snapshots.values().stream()
              .filter(snapshot -> "forget-known-network".equals(snapshot.source()))
              .toList();
      assertEquals(
          List.of(List.of(1, 8, 9), List.of(1, 9), List.of(1)),
          removals.stream()
              .map(
                  snapshot ->
                      snapshot.networks().stream()
                          .map(QuasselCoreControlPort.QuasselCoreNetworkSummary::networkId)
                          .toList())
              .toList());

      socket.writeInbound(
          encodeRpcCall(
              codec,
              "2networkCreated(NetworkId)",
              List.of(new QuasselCoreDatastreamCodec.UserTypeValue("NetworkId", 8))));
      socket.writeInbound(
          encodeRpcCall(
              codec,
              "2displayStatusMsg(QString,QString)",
              List.of("", "nested-network-reobserved")));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ServerResponseLine line
                  && line.message().contains("nested-network-reobserved"));
      assertEquals(
          List.of(1, 8),
          service.quasselCoreNetworks("quassel").stream()
              .map(QuasselCoreControlPort.QuasselCoreNetworkSummary::networkId)
              .toList());
      assertTrue(service.hasEstablishedQuasselCoreSession("quassel"));
    } finally {
      service.shutdownNow();
      snapshots.cancel();
      events.cancel();
    }
  }

  @Test
  void networkLifecycleRpcSlotsUpdateObservedNetworkSnapshot() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", -1, List.of(), Map.of()));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_RPC_CALL,
                "2networkCreated(NetworkId)".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                new QuasselCoreDatastreamCodec.UserTypeValue("NetworkId", 9))));

    long observedDeadline = System.currentTimeMillis() + 2_000L;
    while (System.currentTimeMillis() < observedDeadline
        && service.quasselCoreNetworks("quassel").stream().noneMatch(n -> n.networkId() == 9)) {
      Thread.sleep(10L);
    }
    assertTrue(service.quasselCoreNetworks("quassel").stream().anyMatch(n -> n.networkId() == 9));

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_RPC_CALL,
                "2networkRemoved(NetworkId)".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                new QuasselCoreDatastreamCodec.UserTypeValue("NetworkId", 9))));

    long removedDeadline = System.currentTimeMillis() + 2_000L;
    while (System.currentTimeMillis() < removedDeadline
        && service.quasselCoreNetworks("quassel").stream().anyMatch(n -> n.networkId() == 9)) {
      Thread.sleep(10L);
    }
    assertFalse(service.quasselCoreNetworks("quassel").stream().anyMatch(n -> n.networkId() == 9));
  }

  @Test
  void networkRemovedRpcImmediatelyHidesAuthSeededNetworkId() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue statusBuffer =
        new QuasselCoreDatastreamCodec.BufferInfoValue(100, 9, 0x01, -1, "status");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult(
                "quassel", 9, List.of(9), Map.of(100, statusBuffer)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    long observedDeadline = System.currentTimeMillis() + 2_000L;
    while (System.currentTimeMillis() < observedDeadline
        && service.quasselCoreNetworks("quassel").stream().noneMatch(n -> n.networkId() == 9)) {
      Thread.sleep(10L);
    }
    assertTrue(service.quasselCoreNetworks("quassel").stream().anyMatch(n -> n.networkId() == 9));

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_RPC_CALL,
                "2networkRemoved(NetworkId)".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                new QuasselCoreDatastreamCodec.UserTypeValue("NetworkId", 9))));

    long removedDeadline = System.currentTimeMillis() + 2_000L;
    while (System.currentTimeMillis() < removedDeadline
        && service.quasselCoreNetworks("quassel").stream().anyMatch(n -> n.networkId() == 9)) {
      Thread.sleep(10L);
    }
    assertFalse(service.quasselCoreNetworks("quassel").stream().anyMatch(n -> n.networkId() == 9));
  }

  @Test
  void inFlightNetworkSnapshotDoesNotResurrectRemovedNetwork() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(authHandshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 9, List.of(9), Map.of()));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog,
            connector,
            protocolProbe,
            authHandshake,
            new QuasselCoreDatastreamCodec());
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    CountDownLatch snapshotReadingState = new CountDownLatch(1);
    CountDownLatch resumeSnapshot = new CountDownLatch(1);
    CountDownLatch removalCompleted = new CountDownLatch(1);
    var removalSubscription =
        service
            .quasselCoreNetworkEvents()
            .filter(event -> "forget-known-network".equals(event.source()))
            .subscribe(event -> removalCompleted.countDown());
    try {
      connectAndAwaitEstablishedSession(service, events);
      assertEquals(
          List.of(9),
          service.quasselCoreNetworks("quassel").stream()
              .map(QuasselCoreControlPort.QuasselCoreNetworkSummary::networkId)
              .toList());

      // Gate the snapshot after it has collected the network IDs, without adding a production hook.
      Map<?, ?> sessions =
          assertInstanceOf(Map.class, ReflectionTestUtils.getField(service, "sessions"));
      Object session = sessions.get("quassel");
      @SuppressWarnings("unchecked")
      Map<Integer, Map<String, Object>> networkStates =
          (Map<Integer, Map<String, Object>>)
              ReflectionTestUtils.getField(
                  ReflectionTestUtils.getField(session, "networks"), "states");
      @SuppressWarnings("unchecked")
      Map<String, Object> state = mock(Map.class);
      when(state.entrySet())
          .thenAnswer(
              invocation -> {
                snapshotReadingState.countDown();
                assertTrue(
                    resumeSnapshot.await(5, TimeUnit.SECONDS), "snapshot should be released");
                return Map.<String, Object>of("networkName", "Example").entrySet();
              });
      networkStates.put(9, state);

      try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
        var snapshot = executor.submit(() -> service.quasselCoreNetworks("quassel"));
        try {
          assertTrue(
              snapshotReadingState.await(5, TimeUnit.SECONDS), "snapshot should capture network 9");
          socket.writeInbound(
              encodeSignalProxyFrame(
                  List.of(
                      QuasselCoreDatastreamCodec.SIGNAL_PROXY_RPC_CALL,
                      "2networkRemoved(NetworkId)"
                          .getBytes(java.nio.charset.StandardCharsets.UTF_8),
                      new QuasselCoreDatastreamCodec.UserTypeValue("NetworkId", 9))));
          assertTrue(
              removalCompleted.await(5, TimeUnit.SECONDS), "network removal should complete");
          assertTrue(service.quasselCoreNetworks("quassel").isEmpty());
        } finally {
          resumeSnapshot.countDown();
        }
        // An already-running snapshot can be stale, but completing it must not undo removal.
        snapshot.get(5, TimeUnit.SECONDS);
        assertTrue(
            service.quasselCoreNetworks("quassel").isEmpty(),
            "reading a stale snapshot must not resurrect a removed network");

        socket.writeInbound(
            encodeSignalProxyFrame(
                List.of(
                    QuasselCoreDatastreamCodec.SIGNAL_PROXY_RPC_CALL,
                    "2networkCreated(NetworkId)".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    new QuasselCoreDatastreamCodec.UserTypeValue("NetworkId", 9))));
        awaitCondition(
            () ->
                service.quasselCoreNetworks("quassel").stream().anyMatch(n -> n.networkId() == 9));
      }
    } finally {
      resumeSnapshot.countDown();
      removalSubscription.dispose();
      events.cancel();
      service.shutdownNow();
    }
  }

  @Test
  void featureSnapshotStateIsClearedWhenItsNetworkIsRemoved() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of()));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    try {
      connectAndAwaitEstablishedSession(service, events);

      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                  "NetworkInfo".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                  "1".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                  "sync()".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                  Map.of(
                      "capsEnabled",
                      List.of(
                          "multiline=max-bytes=4096,max-lines=4",
                          "message-tags",
                          "typing",
                          "read-marker"),
                      "isupport",
                      List.of("MONITOR=100")))));

      long deadline = System.currentTimeMillis() + 2_000L;
      while ((!service.isMultilineAvailable("quassel")
              || service.negotiatedMultilineMaxBytes("quassel") != 4096L
              || service.negotiatedMultilineMaxLines("quassel") != 4)
          && System.currentTimeMillis() < deadline) {
        Thread.sleep(10L);
      }
      assertTrue(service.isMultilineAvailable("quassel"));
      assertEquals(4096L, service.negotiatedMultilineMaxBytes("quassel"));
      assertEquals(4, service.negotiatedMultilineMaxLines("quassel"));
      awaitCondition(() -> service.isMonitorAvailable("quassel"));
      assertTrue(service.isTypingAvailable("quassel"));
      assertTrue(service.isReadMarkerAvailable("quassel"));
      assertEquals(100, service.negotiatedMonitorLimit("quassel"));

      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_RPC_CALL,
                  "2networkRemoved(NetworkId)".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                  new QuasselCoreDatastreamCodec.UserTypeValue("NetworkId", 1))));
      awaitCondition(
          () ->
              service.quasselCoreNetworks("quassel").isEmpty()
                  && !service.isMessageTagsAvailable("quassel")
                  && !service.isMonitorAvailable("quassel")
                  && service.negotiatedMultilineMaxBytes("quassel") == 0L);
      assertFalse(service.isMultilineAvailable("quassel"));
      assertFalse(service.isTypingAvailable("quassel"));
      assertFalse(service.isReadMarkerAvailable("quassel"));
      assertFalse(service.isMonitorAvailable("quassel"));
      assertEquals(0L, service.negotiatedMultilineMaxBytes("quassel"));
      assertEquals(0, service.negotiatedMultilineMaxLines("quassel"));
      assertEquals(0, service.negotiatedMonitorLimit("quassel"));
    } finally {
      events.cancel();
      service.shutdownNow();
    }
  }

  @Test
  void capEnvelopeLinesEmitCapabilityChangedEventsAndUpdateAvailability() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue status =
        new QuasselCoreDatastreamCodec.BufferInfoValue(3, 1, 0x01, -1, "status");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of(3, status)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(
                new QuasselCoreDatastreamCodec.MessageValue(
                    700L,
                    TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis()),
                    0x0400,
                    0,
                    status,
                    "irc.example.net",
                    ":irc.example.net CAP quassel ACK :message-tags typing"))));

    awaitEvent(
        events,
        ev ->
            ev instanceof IrcEvent.Ircv3CapabilityChanged cap
                && "ACK".equals(cap.subcommand())
                && "typing".equals(cap.capability())
                && cap.enabled());
    assertTrue(service.isTypingAvailable("quassel"));
  }

  @Test
  void standardReplyEnvelopeLineEmitsStructuredStandardReplyEvent() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue status =
        new QuasselCoreDatastreamCodec.BufferInfoValue(3, 1, 0x01, -1, "status");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of(3, status)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    String raw = ":irc.example.net FAIL PRIVMSG INVALID_TARGET #ircafe :No such channel";
    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(
                new QuasselCoreDatastreamCodec.MessageValue(
                    701L,
                    TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis()),
                    0x0400,
                    0,
                    status,
                    "irc.example.net",
                    raw))));

    awaitEvent(events, ev -> ev instanceof IrcEvent.StandardReply);
    IrcEvent.StandardReply reply =
        events.values().stream()
            .map(ServerIrcEvent::event)
            .filter(IrcEvent.StandardReply.class::isInstance)
            .map(IrcEvent.StandardReply.class::cast)
            .reduce((first, second) -> second)
            .orElseThrow();
    assertEquals(IrcEvent.StandardReplyKind.FAIL, reply.kind());
    assertEquals("PRIVMSG", reply.command());
    assertEquals("INVALID_TARGET", reply.code());
    assertEquals("#ircafe", reply.context());
    assertEquals("No such channel", reply.description());
    assertEquals(raw, reply.rawLine());
  }

  @Test
  void monitorNumericsEmitStructuredMonitorEventsAndHostmaskObservations() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue status =
        new QuasselCoreDatastreamCodec.BufferInfoValue(3, 1, 0x01, -1, "status");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of(3, status)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    long now = TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis());
    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(
                new QuasselCoreDatastreamCodec.MessageValue(
                    810L,
                    now,
                    0x0400,
                    0,
                    status,
                    "irc.example.net",
                    ":irc.example.net 730 quassel :alice!u@h,bob!x@y"))));
    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(
                new QuasselCoreDatastreamCodec.MessageValue(
                    811L,
                    now,
                    0x0400,
                    0,
                    status,
                    "irc.example.net",
                    ":irc.example.net 731 quassel :carol!u@h"))));
    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(
                new QuasselCoreDatastreamCodec.MessageValue(
                    812L,
                    now,
                    0x0400,
                    0,
                    status,
                    "irc.example.net",
                    ":irc.example.net 732 quassel :alice,bob"))));
    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(
                new QuasselCoreDatastreamCodec.MessageValue(
                    813L,
                    now,
                    0x0400,
                    0,
                    status,
                    "irc.example.net",
                    ":irc.example.net 733 quassel :End of MONITOR list"))));
    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(
                new QuasselCoreDatastreamCodec.MessageValue(
                    814L,
                    now,
                    0x0400,
                    0,
                    status,
                    "irc.example.net",
                    ":irc.example.net 734 quassel 100 dave,erin :Monitor list is full"))));

    awaitEvent(events, ev -> ev instanceof IrcEvent.MonitorListFull);
    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                ev ->
                    ev instanceof IrcEvent.MonitorOnlineObserved online
                        && online.nicks().contains("alice")
                        && online.nicks().contains("bob")));
    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                ev ->
                    ev instanceof IrcEvent.MonitorOfflineObserved offline
                        && offline.nicks().contains("carol")));
    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                ev ->
                    ev instanceof IrcEvent.MonitorListObserved listed
                        && listed.nicks().contains("alice")
                        && listed.nicks().contains("bob")));
    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .anyMatch(ev -> ev instanceof IrcEvent.MonitorListEnded));
    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                ev ->
                    ev instanceof IrcEvent.MonitorListFull full
                        && full.limit() == 100
                        && full.nicks().contains("dave")
                        && full.nicks().contains("erin")));
    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                ev ->
                    ev instanceof IrcEvent.UserHostmaskObserved hostmask
                        && "alice".equals(hostmask.nick())
                        && "alice!u@h".equals(hostmask.hostmask())));
  }

  @Test
  void monitorSupportCanBeLearnedFromRpl005MonitorToken() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue status =
        new QuasselCoreDatastreamCodec.BufferInfoValue(3, 1, 0x01, -1, "status");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of(3, status)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    assertFalse(service.isMonitorAvailable("quassel"));
    assertEquals(0, service.negotiatedMonitorLimit("quassel"));

    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(
                new QuasselCoreDatastreamCodec.MessageValue(
                    820L,
                    TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis()),
                    0x0400,
                    0,
                    status,
                    "irc.example.net",
                    ":irc.example.net 005 quassel MONITOR=150 CHANTYPES=# :are supported by this server"))));

    long deadline = System.currentTimeMillis() + 2_000L;
    while (!service.isMonitorAvailable("quassel") && System.currentTimeMillis() < deadline) {
      Thread.sleep(10L);
    }
    assertTrue(service.isMonitorAvailable("quassel"));
    assertEquals(150, service.negotiatedMonitorLimit("quassel"));
    awaitEvent(
        events,
        ev ->
            ev instanceof IrcEvent.ServerResponseLine response
                && response.code() == 5
                && response
                    .rawLine()
                    .equals(
                        ":irc.example.net 005 quassel MONITOR=150 CHANTYPES=# :are supported by this server"));
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.MethodSource("bufferSyncerInitReadMarkerPayloads")
  void bufferSyncerInitDefersReadMarkerUntilMatchingBacklogArrives(List<Object> payload)
      throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue chan =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#ircafe");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of(11, chan)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    ArrayList<Object> initData =
        new ArrayList<>(
            List.of(QuasselCoreDatastreamCodec.SIGNAL_PROXY_INIT_DATA, "BufferSyncer", ""));
    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                "BufferSyncer",
                "global",
                "setMarkerLine(BufferId,MsgId)",
                11,
                41)));
    initData.addAll(payload);
    socket.writeInbound(encodeSignalProxyFrame(initData));
    awaitCondition(() -> service.isReadMarkerAvailable("quassel"));
    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .noneMatch(IrcEvent.ReadMarkerObserved.class::isInstance));
    long anchorSeconds = 1_700_000_500L;
    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                "BacklogManager",
                "",
                "receiveBacklog",
                11,
                List.of(
                    new QuasselCoreDatastreamCodec.MessageValue(
                        41L,
                        anchorSeconds - 10,
                        0x0001,
                        0x80,
                        chan,
                        "alice!u@h",
                        "superseded anchor"),
                    new QuasselCoreDatastreamCodec.MessageValue(
                        42L, anchorSeconds, 0x0001, 0x80, chan, "alice!u@h", "marker anchor")))));

    awaitEvent(events, ev -> ev instanceof IrcEvent.ReadMarkerObserved);
    awaitEvent(events, ev -> ev instanceof IrcEvent.ChatHistoryBatchReceived);
    assertEquals(
        1L,
        events.values().stream()
            .map(ServerIrcEvent::event)
            .filter(IrcEvent.ReadMarkerObserved.class::isInstance)
            .count());
    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                ev ->
                    ev instanceof IrcEvent.ReadMarkerObserved marker
                        && "#ircafe".equals(marker.target())
                        && java.time.Instant.ofEpochSecond(anchorSeconds)
                            .equals(
                                java.time.Instant.parse(
                                    marker.marker().substring("timestamp=".length())))));
  }

  private static List<List<Object>> bufferSyncerInitReadMarkerPayloads() {
    return List.of(
        List.of("MarkerLines", List.of(11, 42)),
        List.of("LastSeenMsg", List.of(11, 42)),
        List.of("LastSeenMsgs".getBytes(java.nio.charset.StandardCharsets.UTF_8), List.of(11, 42)),
        List.of("LastSeenMsg", Map.of("11", 42)),
        List.of(Map.of("MarkerLines", Map.of("11", 42))),
        List.of(Map.of("bufferId", 11, "markerLine", 42)),
        List.of(List.of(Map.of("lastSeenMsgs", List.of(11, 42)))),
        List.of("MarkerLines", List.of(11, 42, 11, 42), Map.of("bufferId", 11, "msgId", 42)));
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(strings = {"buffer", "network"})
  void removingBufferOrNetworkDiscardsItsPendingReadMarker(String removal) throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreDatastreamCodec.BufferInfoValue chan =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#ircafe");
    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of(11, chan)));
    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                "BufferSyncer",
                "global",
                "setMarkerLine(BufferId,MsgId)",
                11,
                42)));
    if ("buffer".equals(removal)) {
      socket.writeInbound(
          encodeRpcCall(datastreamCodec, "2bufferInfoRemoved(BufferInfo)", List.of(chan)));
    } else {
      socket.writeInbound(
          encodeRpcCall(
              datastreamCodec,
              "2networkRemoved(NetworkId)",
              List.of(new QuasselCoreDatastreamCodec.UserTypeValue("NetworkId", 1))));
    }
    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(
                new QuasselCoreDatastreamCodec.MessageValue(
                    42L, 1_700_000_500L, 0x0001, 0, chan, "alice!u@h", "removed marker anchor"))));
    awaitEvent(
        events,
        ev -> ev instanceof IrcEvent.ChannelMessage message && "42".equals(message.messageId()));
    assertTrue(service.isReadMarkerAvailable("quassel"));
    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .noneMatch(IrcEvent.ReadMarkerObserved.class::isInstance));
  }

  @Test
  void bufferSyncerMarkerUsesObservedMessageTimestampWhenKnown() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue chan =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#ircafe");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of(11, chan)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    long knownEpochSeconds = 1_700_000_500L;
    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(
                new QuasselCoreDatastreamCodec.MessageValue(
                    4242L, knownEpochSeconds, 0x0001, 0, chan, "alice!u@h", "known ts"))));
    events.awaitCount(4);

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                "BufferSyncer".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "global".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "setMarkerLine(BufferId,MsgId)".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                new QuasselCoreDatastreamCodec.UserTypeValue("BufferId", 11),
                new QuasselCoreDatastreamCodec.UserTypeValue("MsgId", 4242))));

    awaitEvent(events, ev -> ev instanceof IrcEvent.ReadMarkerObserved);
    IrcEvent.ReadMarkerObserved markerEvent =
        events.values().stream()
            .map(ServerIrcEvent::event)
            .filter(IrcEvent.ReadMarkerObserved.class::isInstance)
            .map(IrcEvent.ReadMarkerObserved.class::cast)
            .reduce((first, second) -> second)
            .orElseThrow();
    String token = markerEvent.marker();
    assertTrue(token.startsWith("timestamp="));
    java.time.Instant parsed = java.time.Instant.parse(token.substring("timestamp=".length()));
    assertEquals(knownEpochSeconds, parsed.getEpochSecond());
  }

  @Test
  void inboundTaggedPrivmsgCarriesIrcv3TagsAndEmitsReplyObservation() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue chan =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#ircafe");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of(11, chan)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(
                new QuasselCoreDatastreamCodec.MessageValue(
                    501L,
                    TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis()),
                    0x0001,
                    0,
                    chan,
                    "alice!u@h",
                    "@+draft/reply=42 :alice!u@h PRIVMSG #ircafe :hello tagged"))));

    awaitEvent(
        events, ev -> ev instanceof IrcEvent.ChannelMessage msg && "501".equals(msg.messageId()));
    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                ev ->
                    ev instanceof IrcEvent.ChannelMessage msg
                        && "#ircafe".equals(msg.channel())
                        && "hello tagged".equals(msg.text())
                        && "42".equals(msg.ircv3Tags().get("draft/reply"))));
    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                ev ->
                    ev instanceof IrcEvent.MessageReplyObserved reply
                        && "alice".equals(reply.from())
                        && "#ircafe".equals(reply.target())
                        && "42".equals(reply.replyToMsgId())));
  }

  @Test
  void inboundTaggedTagmsgEmitsSignalsWithoutChannelMessage() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue chan =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#ircafe");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of(11, chan)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(
                new QuasselCoreDatastreamCodec.MessageValue(
                    502L,
                    TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis()),
                    0x0001,
                    0,
                    chan,
                    "alice!u@h",
                    "@+typing=active;+draft/react=thumbsup;+draft/reply=42;+draft/delete=99;+draft/read-marker=timestamp=2026-03-03T12:00:00.000Z :alice!u@h TAGMSG #ircafe"))));
    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(
                new QuasselCoreDatastreamCodec.MessageValue(
                    503L,
                    TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis()),
                    0x0001,
                    0,
                    chan,
                    "alice!u@h",
                    "@+draft/unreact=thumbsup;+draft/reply=42 :alice!u@h TAGMSG #ircafe"))));

    // The status RPC follows both TAGMSG frames, so suppression checks also see completed handling.
    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayStatusMsg(QString,QString)",
            List.of("network", "tagmsg replay complete")));
    awaitEvent(
        events,
        ev ->
            ev instanceof IrcEvent.ServerResponseLine response
                && response.message().contains("tagmsg replay complete"));
    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .anyMatch(ev -> ev instanceof IrcEvent.UserTypingObserved));
    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                ev ->
                    ev instanceof IrcEvent.MessageReactObserved react
                        && "thumbsup".equals(react.reaction())
                        && "42".equals(react.messageId())));
    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                ev ->
                    ev instanceof IrcEvent.MessageUnreactObserved unreact
                        && "thumbsup".equals(unreact.reaction())
                        && "42".equals(unreact.messageId())));
    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                ev ->
                    ev instanceof IrcEvent.MessageRedactionObserved redaction
                        && "99".equals(redaction.messageId())));
    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                ev ->
                    ev instanceof IrcEvent.ReadMarkerObserved marker
                        && marker.marker().contains("timestamp=")));
    assertFalse(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                ev ->
                    ev instanceof IrcEvent.ChannelMessage msg
                        && ("502".equals(msg.messageId()) || "503".equals(msg.messageId()))));
  }

  @Test
  void inboundRedactCommandLineEmitsMessageRedactionObserved() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue chan =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#ircafe");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of(11, chan)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(
                new QuasselCoreDatastreamCodec.MessageValue(
                    503L,
                    TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis()),
                    0x0001,
                    0,
                    chan,
                    "alice!u@h",
                    ":alice!u@h REDACT #ircafe 777 :cleanup"))));

    awaitEvent(events, ev -> ev instanceof IrcEvent.MessageRedactionObserved);
    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                ev ->
                    ev instanceof IrcEvent.MessageRedactionObserved redaction
                        && "#ircafe".equals(redaction.target())
                        && "777".equals(redaction.messageId())));
  }

  @Test
  void requestLagProbeUsesSignalProxyHeartbeatAndRecordsRtt() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec =
        org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of()));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    connectAndAwaitEstablishedSession(service, events);

    service.requestLagProbe("quassel").blockingAwait();

    ArgumentCaptor<QuasselCoreDatastreamCodec.QtDateTimeValue> probeCaptor =
        ArgumentCaptor.forClass(QuasselCoreDatastreamCodec.QtDateTimeValue.class);
    verify(datastreamCodec)
        .writeSignalProxyHeartBeat(any(OutputStream.class), probeCaptor.capture());
    QuasselCoreDatastreamCodec.QtDateTimeValue token = probeCaptor.getValue();

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(QuasselCoreDatastreamCodec.SIGNAL_PROXY_HEARTBEAT_REPLY, token)));

    long deadline = System.currentTimeMillis() + 2_000L;
    while (service.lastMeasuredLagMs("quassel").isEmpty()
        && System.currentTimeMillis() < deadline) {
      Thread.sleep(10L);
    }
    assertTrue(service.lastMeasuredLagMs("quassel").isPresent());
  }

  @Test
  void failedHeartbeatWriteCancelsProbeAndPreservesPreviousLagSample() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec codec = org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IOException failure = new IOException("heartbeat write failed");
    var failHeartbeat = new java.util.concurrent.atomic.AtomicBoolean(false);
    org.mockito.Mockito.doAnswer(
            invocation -> {
              if (failHeartbeat.get()) throw failure;
              return invocation.callRealMethod();
            })
        .when(codec)
        .writeSignalProxyHeartBeat(any(OutputStream.class), any());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(authHandshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of()));
    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, codec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    try {
      connectAndAwaitEstablishedSession(service, events);
      service.requestLagProbe("quassel").blockingAwait();
      ArgumentCaptor<QuasselCoreDatastreamCodec.QtDateTimeValue> tokens =
          ArgumentCaptor.forClass(QuasselCoreDatastreamCodec.QtDateTimeValue.class);
      verify(codec).writeSignalProxyHeartBeat(eq(socket.getOutputStream()), tokens.capture());
      var first = tokens.getValue();
      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(QuasselCoreDatastreamCodec.SIGNAL_PROXY_HEARTBEAT_REPLY, first)));
      socket.writeInbound(
          encodeRpcCall(
              codec, "2displayStatusMsg(QString,QString)", List.of("", "first-lag-recorded")));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ServerResponseLine line
                  && line.message().contains("first-lag-recorded"));
      var measured = service.lastMeasuredLagMs("quassel");
      assertTrue(measured.isPresent());

      failHeartbeat.set(true);
      service.requestLagProbe("quassel").test().awaitDone(2, TimeUnit.SECONDS).assertError(failure);
      verify(codec, times(2))
          .writeSignalProxyHeartBeat(eq(socket.getOutputStream()), tokens.capture());
      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(QuasselCoreDatastreamCodec.SIGNAL_PROXY_HEARTBEAT_REPLY, tokens.getValue())));
      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(QuasselCoreDatastreamCodec.SIGNAL_PROXY_HEARTBEAT_REPLY, first)));
      socket.writeInbound(
          encodeRpcCall(
              codec, "2displayStatusMsg(QString,QString)", List.of("", "canceled-probe-ignored")));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ServerResponseLine line
                  && line.message().contains("canceled-probe-ignored"));
      assertEquals(measured, service.lastMeasuredLagMs("quassel"));
      assertTrue(service.hasEstablishedQuasselCoreSession("quassel"));
    } finally {
      service.shutdownNow();
      events.cancel();
    }
  }

  @Test
  void heartbeatLagIsSessionScopedAcrossDisconnectAndReconnect() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec codec = org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket firstSocket = new BlockingSocket();
    BlockingSocket secondSocket = new BlockingSocket();
    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(firstSocket, secondSocket);
    when(protocolProbe.negotiate(any(Socket.class)))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(authHandshake.authenticate(any(Socket.class), eq(server)))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of()));
    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, codec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    try {
      connectAndAwaitEstablishedSession(service, events);
      service.requestLagProbe("quassel").blockingAwait();
      ArgumentCaptor<QuasselCoreDatastreamCodec.QtDateTimeValue> tokens =
          ArgumentCaptor.forClass(QuasselCoreDatastreamCodec.QtDateTimeValue.class);
      verify(codec).writeSignalProxyHeartBeat(eq(firstSocket.getOutputStream()), tokens.capture());
      var oldToken = tokens.getValue();
      firstSocket.writeInbound(
          encodeSignalProxyFrame(
              List.of(QuasselCoreDatastreamCodec.SIGNAL_PROXY_HEARTBEAT_REPLY, oldToken)));
      firstSocket.writeInbound(
          encodeRpcCall(
              codec,
              "2displayStatusMsg(QString,QString)",
              List.of("", "old-session-lag-recorded")));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ServerResponseLine line
                  && line.message().contains("old-session-lag-recorded"));
      assertTrue(service.lastMeasuredLagMs("quassel").isPresent());
      service.disconnect("quassel").blockingAwait();
      assertTrue(service.lastMeasuredLagMs("quassel").isEmpty());
      connectAndAwaitEstablishedSession(service, events);
      assertTrue(service.lastMeasuredLagMs("quassel").isEmpty());

      secondSocket.writeInbound(
          encodeSignalProxyFrame(
              List.of(QuasselCoreDatastreamCodec.SIGNAL_PROXY_HEARTBEAT_REPLY, oldToken)));
      secondSocket.writeInbound(
          encodeSignalProxyFrame(
              List.of(QuasselCoreDatastreamCodec.SIGNAL_PROXY_HEARTBEAT, oldToken)));
      secondSocket.writeInbound(
          encodeRpcCall(
              codec,
              "2displayStatusMsg(QString,QString)",
              List.of("", "unsolicited-heartbeat-handled")));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ServerResponseLine line
                  && line.message().contains("unsolicited-heartbeat-handled"));
      assertTrue(service.lastMeasuredLagMs("quassel").isEmpty());
      verify(codec).writeSignalProxyHeartBeatReply(secondSocket.getOutputStream(), oldToken);

      service.requestLagProbe("quassel").blockingAwait();
      verify(codec).writeSignalProxyHeartBeat(eq(secondSocket.getOutputStream()), tokens.capture());
      secondSocket.writeInbound(
          encodeSignalProxyFrame(
              List.of(QuasselCoreDatastreamCodec.SIGNAL_PROXY_HEARTBEAT_REPLY, tokens.getValue())));
      secondSocket.writeInbound(
          encodeRpcCall(
              codec,
              "2displayStatusMsg(QString,QString)",
              List.of("", "new-session-lag-recorded")));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ServerResponseLine line
                  && line.message().contains("new-session-lag-recorded"));
      assertTrue(service.lastMeasuredLagMs("quassel").isPresent());
    } finally {
      service.shutdownNow();
      firstSocket.close();
      secondSocket.close();
      events.cancel();
    }
  }

  @Test
  void requestChatHistoryBeforeSelectorUsesBacklogSyncCall() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec =
        org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue chan =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#ircafe");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of(11, chan)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    connectAndAwaitEstablishedSession(service, events);

    service.requestChatHistoryBefore("quassel", "#ircafe", "msgid=100", 25).blockingAwait();

    verify(datastreamCodec)
        .writeSignalProxySync(
            socket.getOutputStream(),
            "BacklogManager",
            "",
            "requestBacklog",
            List.of(
                new QuasselCoreDatastreamCodec.UserTypeValue("BufferId", 11),
                new QuasselCoreDatastreamCodec.UserTypeValue("MsgId", -1),
                new QuasselCoreDatastreamCodec.UserTypeValue("MsgId", 100),
                25,
                0));
  }

  @Test
  void requestChatHistoryLatestAroundAndBetweenUseBacklogSyncCalls() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec =
        org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue chan =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#ircafe");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of(11, chan)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    connectAndAwaitEstablishedSession(service, events);

    service.requestChatHistoryLatest("quassel", "#ircafe", "msgid=100", 30).blockingAwait();
    service.requestChatHistoryAround("quassel", "#ircafe", "msgid=100", 20).blockingAwait();
    service
        .requestChatHistoryBetween("quassel", "#ircafe", "msgid=80", "msgid=100", 40)
        .blockingAwait();

    verify(datastreamCodec)
        .writeSignalProxySync(
            socket.getOutputStream(),
            "BacklogManager",
            "",
            "requestBacklog",
            List.of(
                new QuasselCoreDatastreamCodec.UserTypeValue("BufferId", 11),
                new QuasselCoreDatastreamCodec.UserTypeValue("MsgId", 101),
                new QuasselCoreDatastreamCodec.UserTypeValue("MsgId", -1),
                30,
                0));
    verify(datastreamCodec)
        .writeSignalProxySync(
            socket.getOutputStream(),
            "BacklogManager",
            "",
            "requestBacklog",
            List.of(
                new QuasselCoreDatastreamCodec.UserTypeValue("BufferId", 11),
                new QuasselCoreDatastreamCodec.UserTypeValue("MsgId", 90),
                new QuasselCoreDatastreamCodec.UserTypeValue("MsgId", 110),
                20,
                0));
    verify(datastreamCodec)
        .writeSignalProxySync(
            socket.getOutputStream(),
            "BacklogManager",
            "",
            "requestBacklog",
            List.of(
                new QuasselCoreDatastreamCodec.UserTypeValue("BufferId", 11),
                new QuasselCoreDatastreamCodec.UserTypeValue("MsgId", 81),
                new QuasselCoreDatastreamCodec.UserTypeValue("MsgId", 100),
                40,
                0));
  }

  @Test
  void requestChatHistoryLatestWildcardUsesDefaultWindowAndClampedLimit() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec =
        org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue chan =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#ircafe");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of(11, chan)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    // Capture the request before a session exists; session lookup must happen on subscription.
    var request = service.requestChatHistoryLatest("quassel", "#ircafe", "*", 999);
    org.mockito.Mockito.verifyNoInteractions(datastreamCodec);
    connectAndAwaitEstablishedSession(service, events);

    request.blockingAwait();
    request.blockingAwait();

    verify(datastreamCodec, times(2))
        .writeSignalProxySync(
            socket.getOutputStream(),
            "BacklogManager",
            "",
            "requestBacklog",
            List.of(
                new QuasselCoreDatastreamCodec.UserTypeValue("BufferId", 11),
                new QuasselCoreDatastreamCodec.UserTypeValue("MsgId", -1),
                new QuasselCoreDatastreamCodec.UserTypeValue("MsgId", -1),
                200,
                0));
  }

  @Test
  void timestampHistorySelectorsUseCachedSamplesForBoundsAndMixedRangeDirection() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec =
        org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue chan =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#ircafe");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of(11, chan)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(
                new QuasselCoreDatastreamCodec.MessageValue(
                    100L, 1_700_000_000L, 0x0001, 0, chan, "alice!u@h", "older"))));
    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(
                new QuasselCoreDatastreamCodec.MessageValue(
                    200L, 1_700_000_100L, 0x0001, 0, chan, "alice!u@h", "newer"))));
    events.awaitCount(5);

    String selector = "timestamp=" + java.time.Instant.ofEpochSecond(1_700_000_050L);
    service.requestChatHistoryBefore("quassel", "#ircafe", selector, 25).blockingAwait();
    service
        .requestChatHistoryBefore("quassel", "#ircafe", Instant.ofEpochSecond(1_700_000_050L), 25)
        .blockingAwait();

    verify(datastreamCodec, times(2))
        .writeSignalProxySync(
            socket.getOutputStream(),
            "BacklogManager",
            "",
            "requestBacklog",
            List.of(
                new QuasselCoreDatastreamCodec.UserTypeValue("BufferId", 11),
                new QuasselCoreDatastreamCodec.UserTypeValue("MsgId", -1),
                new QuasselCoreDatastreamCodec.UserTypeValue("MsgId", 200),
                25,
                0));
    service
        .requestChatHistoryBetween("quassel", "#ircafe", "msgid=100", selector, 25)
        .blockingAwait();
    service
        .requestChatHistoryBetween("quassel", "#ircafe", selector, "msgid=100", 25)
        .blockingAwait();
    verify(datastreamCodec, times(2))
        .writeSignalProxySync(
            socket.getOutputStream(),
            "BacklogManager",
            "",
            "requestBacklog",
            List.of(
                new QuasselCoreDatastreamCodec.UserTypeValue("BufferId", 11),
                new QuasselCoreDatastreamCodec.UserTypeValue("MsgId", 101),
                new QuasselCoreDatastreamCodec.UserTypeValue("MsgId", 200),
                25,
                0));
  }

  @Test
  void emptyOrNonTextBacklogResponsesEmitAnEmptyHistoryBatchForTheKnownBuffer() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec codec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreDatastreamCodec.BufferInfoValue channel =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#ircafe");
    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of(11, channel)));
    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, codec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    try {
      connectAndAwaitEstablishedSession(service, events);
      for (List<Object> payload :
          List.of(
              List.<Object>of(11, -1, -1, 10, 0, List.of()),
              List.<Object>of(channel, List.of()),
              List.<Object>of(
                  11,
                  List.of(
                      new QuasselCoreDatastreamCodec.MessageValue(
                          42, 1_700_000_000L, 0x0020, 0x80, channel, "alice!u@h", "joined"))))) {
        long before =
            events.values().stream()
                .filter(event -> event.event() instanceof IrcEvent.ChatHistoryBatchReceived)
                .count();
        List<Object> frame =
            new ArrayList<>(
                List.of(
                    QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                    "BacklogManager",
                    "",
                    "receiveBacklog"));
        frame.addAll(payload);
        socket.writeInbound(encodeSignalProxyFrame(frame));
        awaitCondition(
            () ->
                events.values().stream()
                        .filter(event -> event.event() instanceof IrcEvent.ChatHistoryBatchReceived)
                        .count()
                    > before);
        IrcEvent.ChatHistoryBatchReceived batch =
            events.values().stream()
                .map(ServerIrcEvent::event)
                .filter(IrcEvent.ChatHistoryBatchReceived.class::isInstance)
                .map(IrcEvent.ChatHistoryBatchReceived.class::cast)
                .toList()
                .getLast();
        assertEquals("#ircafe", batch.target());
        assertTrue(batch.entries().isEmpty());
      }
      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                  "BacklogManager",
                  "",
                  "receiveBacklog",
                  999,
                  11,
                  -1,
                  10,
                  0,
                  List.of())));
      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                  "BacklogManager",
                  "",
                  "receiveBacklog",
                  11,
                  List.of(
                      new QuasselCoreDatastreamCodec.MessageValue(
                          43,
                          1_700_000_001L,
                          0x0001,
                          0x80,
                          channel,
                          "alice!u@h",
                          "reply sentinel")))));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ChatHistoryBatchReceived batch
                  && batch.entries().stream()
                      .anyMatch(entry -> "reply sentinel".equals(entry.text())));
      assertEquals(
          4,
          events.values().stream()
              .filter(event -> event.event() instanceof IrcEvent.ChatHistoryBatchReceived)
              .count(),
          "the unknown buffer ID must not be confused with a message ID for a known buffer");
    } finally {
      events.cancel();
      service.shutdownNow();
    }
  }

  @Test
  void nativeBacklogKeepsQualifiedTargetsStableOrderingAndReadMarkerBeforeBatch() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec codec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    var first = new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 2, -1, "#dupe");
    var second = new QuasselCoreDatastreamCodec.BufferInfoValue(22, 2, 2, -1, "#dupe");
    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult(
                "quassel", 1, List.of(1, 2), Map.of(11, first, 22, second)));
    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, codec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    try {
      connectAndAwaitEstablishedSession(service, events);
      long seconds = 1_700_000_000L;
      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                  "BufferSyncer",
                  "",
                  "setMarkerLine",
                  22,
                  30)));
      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                  "BacklogManager",
                  "",
                  "receiveBacklog",
                  22,
                  List.of(
                      new QuasselCoreDatastreamCodec.MessageValue(
                          30, seconds + 30, 2, 0x80, second, "alice!u@h", "first duplicate"),
                      new QuasselCoreDatastreamCodec.MessageValue(
                          20, seconds + 20, 0x20, 0x80, second, "alice!u@h", "joined"),
                      new QuasselCoreDatastreamCodec.MessageValue(
                          10, seconds + 10, 1, 0x80, second, "alice!u@h", "oldest"),
                      new QuasselCoreDatastreamCodec.MessageValue(
                          30, seconds + 30, 4, 0x80, second, "bob!u@h", "second duplicate")))));
      awaitEvent(events, event -> event instanceof IrcEvent.ChatHistoryBatchReceived);
      List<IrcEvent> observed = events.values().stream().map(ServerIrcEvent::event).toList();
      var batch =
          observed.stream()
              .filter(IrcEvent.ChatHistoryBatchReceived.class::isInstance)
              .map(IrcEvent.ChatHistoryBatchReceived.class::cast)
              .findFirst()
              .orElseThrow();
      var marker =
          observed.stream()
              .filter(IrcEvent.ReadMarkerObserved.class::isInstance)
              .map(IrcEvent.ReadMarkerObserved.class::cast)
              .findFirst()
              .orElseThrow();
      String target = "#dupe{net:network-2}";
      assertEquals(target, batch.target());
      assertEquals(
          List.of("10", "30", "30"),
          batch.entries().stream().map(ChatHistoryEntry::messageId).toList());
      assertEquals(
          List.of("oldest", "first duplicate", "second duplicate"),
          batch.entries().stream().map(ChatHistoryEntry::text).toList());
      assertEquals(
          List.of(
              ChatHistoryEntry.Kind.PRIVMSG,
              ChatHistoryEntry.Kind.NOTICE,
              ChatHistoryEntry.Kind.ACTION),
          batch.entries().stream().map(ChatHistoryEntry::kind).toList());
      assertTrue(batch.entries().stream().allMatch(entry -> target.equals(entry.target())));
      assertEquals(target, marker.target());
      assertEquals(
          Instant.ofEpochSecond(seconds + 30),
          Instant.parse(marker.marker().substring("timestamp=".length())));
      assertTrue(observed.indexOf(marker) < observed.indexOf(batch));
      assertEquals("quassel-backlog-sync-1", batch.batchId());

      socket.writeInbound(
          encodeRpcCall(
              codec,
              "2displayMsg(Message)",
              List.of(
                  new QuasselCoreDatastreamCodec.MessageValue(
                      40, seconds + 40, 4, 0x80, second, "bob!u@h", "single backlog action"))));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ChatHistoryBatchReceived history
                  && "quassel-backlog-40-2".equals(history.batchId())
                  && target.equals(history.target()));
    } finally {
      service.shutdownNow();
      events.cancel();
    }
  }

  @Test
  void removedBufferBacklogCannotCompleteAnotherBuffersRequest() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec codec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    var removed = new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 2, -1, "#removed");
    var remaining = new QuasselCoreDatastreamCodec.BufferInfoValue(22, 1, 2, -1, "#remaining");
    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult(
                "quassel", 1, List.of(1), Map.of(11, removed, 22, remaining)));
    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, codec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    try {
      connectAndAwaitEstablishedSession(service, events);
      socket.writeInbound(encodeRpcCall(codec, "2bufferInfoRemoved(BufferInfo)", List.of(removed)));
      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                  "BacklogManager",
                  "",
                  "receiveBacklog",
                  11,
                  remaining,
                  List.of(
                      new QuasselCoreDatastreamCodec.MessageValue(
                          41,
                          1_700_000_000L,
                          1,
                          0x80,
                          remaining,
                          "alice!u@h",
                          "stale response")))));
      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                  "BacklogManager",
                  "",
                  "receiveBacklog",
                  22,
                  List.of())));
      awaitEvent(events, event -> event instanceof IrcEvent.ChatHistoryBatchReceived);
      List<IrcEvent.ChatHistoryBatchReceived> batches =
          events.values().stream()
              .map(ServerIrcEvent::event)
              .filter(IrcEvent.ChatHistoryBatchReceived.class::isInstance)
              .map(IrcEvent.ChatHistoryBatchReceived.class::cast)
              .toList();
      assertEquals(1, batches.size());
      assertEquals("#remaining", batches.getFirst().target());
      assertTrue(batches.getFirst().entries().isEmpty());
      assertEquals("quassel-backlog-sync-1", batches.getFirst().batchId());

      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                  "BacklogManager",
                  "",
                  "receiveBacklog",
                  Map.of(
                      "messages",
                      List.of(
                          new QuasselCoreDatastreamCodec.MessageValue(
                              42,
                              1_700_000_001L,
                              1,
                              0x80,
                              remaining,
                              "alice!u@h",
                              "nested fallback"))))));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ChatHistoryBatchReceived batch
                  && "quassel-backlog-sync-2".equals(batch.batchId())
                  && "#remaining".equals(batch.target())
                  && batch.entries().size() == 1
                  && "nested fallback".equals(batch.entries().getFirst().text()));
    } finally {
      service.shutdownNow();
      events.cancel();
    }
  }

  @Test
  void requestChatHistoryRejectsInvalidTimestampSelector() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec =
        org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue chan =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#ircafe");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of(11, chan)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    connectAndAwaitEstablishedSession(service, events);

    IllegalArgumentException err =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                service
                    .requestChatHistoryBefore(
                        "quassel", "#ircafe", "timestamp=not-a-real-instant", 10)
                    .blockingAwait());
    assertTrue(err.getMessage().contains("ISO-8601"));
  }

  @Test
  void inboundDisplayMsgAndStatusMsgAreBridgedToIrcEvents() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue knownChannelBuffer =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#ircafe");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult(
                "quassel", 1, List.of(1), Map.of(11, knownChannelBuffer)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    connectAndAwaitEstablishedSession(service, events);

    QuasselCoreDatastreamCodec.MessageValue message =
        new QuasselCoreDatastreamCodec.MessageValue(
            42L,
            1_700_000_000L,
            0x0001,
            0,
            new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0, -1, ""),
            "alice!user@example.net",
            "hello from core");

    socket.writeInbound(encodeRpcCall(datastreamCodec, "2displayMsg(Message)", List.of(message)));
    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayStatusMsg(QString,QString)",
            List.of("libera", "connected via bouncer")));

    events.awaitCount(5);

    IrcEvent.ChannelMessage channelMessage =
        assertInstanceOf(IrcEvent.ChannelMessage.class, events.values().get(3).event());
    assertEquals("#ircafe", channelMessage.channel());
    assertEquals("alice", channelMessage.from());
    assertEquals("hello from core", channelMessage.text());
    assertEquals("42", channelMessage.messageId());

    IrcEvent.ServerResponseLine status =
        assertInstanceOf(IrcEvent.ServerResponseLine.class, events.values().get(4).event());
    assertEquals("libera: connected via bouncer", status.message());

    service.disconnect("quassel").blockingAwait();
  }

  @Test
  void numericServerRepliesPreserveIrcCodeAndRawLine() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue status =
        new QuasselCoreDatastreamCodec.BufferInfoValue(3, 1, 0x01, -1, "status");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of(3, status)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(
                new QuasselCoreDatastreamCodec.MessageValue(
                    44L,
                    TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis()),
                    0x0400,
                    0,
                    status,
                    "irc.example.net",
                    ":irc.example.net 401 quassel Ghost :No such nick/channel"))));

    events.awaitCount(4);
    IrcEvent.ServerResponseLine response =
        assertInstanceOf(IrcEvent.ServerResponseLine.class, events.values().get(3).event());
    assertEquals(401, response.code());
    assertEquals("No such nick/channel", response.message());
    assertEquals(":irc.example.net 401 quassel Ghost :No such nick/channel", response.rawLine());
  }

  @ParameterizedTest
  @ValueSource(
      ints = {
        QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
        QuasselCoreDatastreamCodec.SIGNAL_PROXY_INIT_DATA
      })
  void syncOrInitFrameEmitsReadinessAfterStateAndDoesNotRepeat(int requestType) throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of()));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    try {
      connectAndAwaitEstablishedSession(service, events);
      Map<?, ?> sessions =
          assertInstanceOf(Map.class, ReflectionTestUtils.getField(service, "sessions"));
      QuasselCoreSession session =
          assertInstanceOf(QuasselCoreSession.class, sessions.get("quassel"));
      awaitCondition(() -> session.readiness.fallbackTask.get() != null);
      var fallback = session.readiness.fallbackTask.get();
      byte[] frame = encodeStateSnapshot(requestType, "BufferSyncer", "global", Map.of());
      socket.writeInbound(frame);

      events.awaitCount(6);
      IrcEvent.ConnectionFeaturesUpdated nativeFeatures =
          assertInstanceOf(
              IrcEvent.ConnectionFeaturesUpdated.class, events.values().get(3).event());
      assertEquals("quassel-buffer-syncer", nativeFeatures.source());
      assertTrue(service.isReadMarkerAvailable("quassel"));
      assertInstanceOf(IrcEvent.ConnectionReady.class, events.values().get(4).event());
      IrcEvent.ConnectionFeaturesUpdated updated =
          assertInstanceOf(
              IrcEvent.ConnectionFeaturesUpdated.class, events.values().get(5).event());
      assertEquals("quassel-phase=sync-ready;detail=quassel-sync", updated.source());

      socket.writeInbound(frame);
      socket.writeInbound(
          encodeRpcCall(
              datastreamCodec, "2displayStatusMsg(QString,QString)", List.of("", "repeated-sync")));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ServerResponseLine line
                  && line.message().contains("repeated-sync"));
      assertEquals(
          1,
          events.values().stream()
              .map(ServerIrcEvent::event)
              .filter(IrcEvent.ConnectionReady.class::isInstance)
              .count());
      assertEquals(
          1,
          events.values().stream()
              .map(ServerIrcEvent::event)
              .filter(
                  event ->
                      event instanceof IrcEvent.ConnectionFeaturesUpdated features
                          && updated.source().equals(features.source()))
              .count());
      assertTrue(fallback.isDisposed());
      assertNull(session.readiness.fallbackTask.get());
    } finally {
      events.cancel();
      service.shutdownNow();
      socket.close();
    }
  }

  @Test
  void readinessFallbackPublishesWithoutInventingNativeFeatureSupport() throws Exception {
    ServerCatalog catalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe probe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake handshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec codec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    when(catalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(probe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(handshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of()));
    var service = QuasselRuntimeTestFixtures.service(catalog, connector, probe, handshake, codec);
    var events = service.events().test();
    var ready =
        service
            .events()
            .map(ServerIrcEvent::event)
            .ofType(IrcEvent.ConnectionReady.class)
            .firstElement()
            .test();
    try {
      connectAndAwaitEstablishedSession(service, events);
      ready.awaitDone(5, TimeUnit.SECONDS).assertComplete().assertNoErrors().assertValueCount(1);
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ConnectionFeaturesUpdated features
                  && features.source().equals("quassel-phase=sync-ready;detail=quassel-sync"));
      assertInstanceOf(IrcEvent.ConnectionReady.class, events.values().get(3).event());
      assertFalse(service.isReadMarkerAvailable("quassel"));
      assertFalse(service.isMessageTagsAvailable("quassel"));
      assertTrue(service.hasEstablishedQuasselCoreSession("quassel"));
      Map<?, ?> sessions =
          assertInstanceOf(Map.class, ReflectionTestUtils.getField(service, "sessions"));
      QuasselCoreSession session =
          assertInstanceOf(QuasselCoreSession.class, sessions.get("quassel"));
      assertNull(session.readiness.fallbackTask.get());
    } finally {
      ready.dispose();
      events.cancel();
      service.shutdownNow();
      socket.close();
    }
  }

  @Test
  void disconnectFromReadyObserverCompletesWithoutPublishingLateReadinessFeatures()
      throws Exception {
    ServerCatalog catalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe probe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake handshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec codec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    when(catalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(probe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(handshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of()));
    var service = QuasselRuntimeTestFixtures.service(catalog, connector, probe, handshake, codec);
    var events = service.events().test();
    var completed = new java.util.concurrent.atomic.AtomicBoolean();
    var error = new java.util.concurrent.atomic.AtomicReference<Throwable>();
    var callbackEnded = new CountDownLatch(1);
    var readyObserver =
        service
            .events()
            .filter(event -> event.event() instanceof IrcEvent.ConnectionReady)
            .subscribe(
                event -> {
                  completed.set(
                      service
                          .disconnect("quassel", "ready observer closed")
                          .blockingAwait(2, TimeUnit.SECONDS));
                  callbackEnded.countDown();
                },
                failure -> {
                  error.set(failure);
                  callbackEnded.countDown();
                });
    try {
      connectAndAwaitEstablishedSession(service, events);
      socket.writeInbound(
          encodeStateSnapshot(
              QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC, "BufferSyncer", "global", Map.of()));
      assertTrue(callbackEnded.await(3, TimeUnit.SECONDS));
      assertNull(error.get());
      assertTrue(completed.get(), "disconnect must not block on the readiness observer");
      awaitEvent(events, IrcEvent.Disconnected.class::isInstance);
      List<IrcEvent> lifecycle =
          events.values().stream()
              .map(ServerIrcEvent::event)
              .filter(
                  event ->
                      event instanceof IrcEvent.ConnectionReady
                          || event instanceof IrcEvent.Disconnected)
              .toList();
      assertEquals(2, lifecycle.size());
      assertInstanceOf(IrcEvent.ConnectionReady.class, lifecycle.getFirst());
      assertEquals(
          "ready observer closed",
          assertInstanceOf(IrcEvent.Disconnected.class, lifecycle.getLast()).reason());
      assertFalse(
          events.values().stream()
              .map(ServerIrcEvent::event)
              .anyMatch(
                  event ->
                      event instanceof IrcEvent.ConnectionFeaturesUpdated features
                          && features
                              .source()
                              .equals("quassel-phase=sync-ready;detail=quassel-sync")));
      assertFalse(service.hasEstablishedQuasselCoreSession("quassel"));
      assertTrue(socket.isClosed());
    } finally {
      readyObserver.dispose();
      events.cancel();
      service.shutdownNow();
      socket.close();
    }
  }

  @Test
  void nativeDisplayLifecycleKeepsSecondaryNickAndMembershipIsolated() throws Exception {
    ServerCatalog catalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe probe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake handshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec codec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    var primary = new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 2, -1, "#shared");
    var secondary = new QuasselCoreDatastreamCodec.BufferInfoValue(22, 2, 2, -1, "#shared");
    when(catalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(probe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(handshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult(
                "quassel", 1, List.of(1, 2), Map.of(11, primary, 22, secondary)));
    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(catalog, connector, probe, handshake, codec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    try {
      connectAndAwaitEstablishedSession(service, events);
      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                  "Network",
                  "2",
                  "setMyNick",
                  "sidecar")));
      long timestamp = 1_700_000_700L;
      List<QuasselCoreDatastreamCodec.MessageValue> messages =
          List.of(
              new QuasselCoreDatastreamCodec.MessageValue(
                  1, timestamp, 0x20, 0, primary, "quassel!u@h", "joined"),
              new QuasselCoreDatastreamCodec.MessageValue(
                  2, timestamp, 0x20, 0, secondary, "sidecar!u@h", "joined"),
              new QuasselCoreDatastreamCodec.MessageValue(
                  3, timestamp, 0x40, 0, secondary, "sidecar!u@h", "(bye)"),
              new QuasselCoreDatastreamCodec.MessageValue(
                  4, timestamp, 0x20, 0, secondary, "sidecar!u@h", "joined"),
              new QuasselCoreDatastreamCodec.MessageValue(
                  5, timestamp, 0x20, 0, primary, "quassel!u@h", "joined"),
              new QuasselCoreDatastreamCodec.MessageValue(
                  6, timestamp, 8, 0, secondary, "sidecar!u@h", "sidecar is now known as renamed"),
              new QuasselCoreDatastreamCodec.MessageValue(
                  7, timestamp, 0x100, 0, secondary, "ops!u@h", "kicked renamed (gone)"),
              new QuasselCoreDatastreamCodec.MessageValue(
                  8, timestamp, 0x20, 0, secondary, "renamed!u@h", "joined"),
              new QuasselCoreDatastreamCodec.MessageValue(
                  9, timestamp, 0x20, 0, primary, "quassel!u@h", "joined"));
      for (var message : messages) {
        socket.writeInbound(encodeRpcCall(codec, "2displayMsg(Message)", List.of(message)));
      }
      socket.writeInbound(
          encodeRpcCall(
              codec,
              "2displayStatusMsg(QString,QString)",
              List.of("", "native-display-lifecycle-complete")));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ServerResponseLine line
                  && line.message().contains("native-display-lifecycle-complete"));
      Instant at = Instant.ofEpochSecond(timestamp);
      String firstTarget = "#shared{net:network-1}";
      String secondTarget = "#shared{net:network-2}";
      List<IrcEvent> lifecycle =
          events.values().stream()
              .map(ServerIrcEvent::event)
              .filter(
                  event ->
                      event instanceof IrcEvent.JoinedChannel
                          || event instanceof IrcEvent.LeftChannel
                          || event instanceof IrcEvent.UserNickChangedChannel
                          || event instanceof IrcEvent.KickedFromChannel
                          || event instanceof IrcEvent.NickChanged
                          || event instanceof IrcEvent.UserHostmaskObserved
                          || event instanceof IrcEvent.UserJoinedChannel
                          || event instanceof IrcEvent.UserPartedChannel)
              .toList();
      assertEquals(
          List.of(
              new IrcEvent.JoinedChannel(at, firstTarget),
              new IrcEvent.JoinedChannel(at, secondTarget),
              new IrcEvent.LeftChannel(at, secondTarget, "bye"),
              new IrcEvent.JoinedChannel(at, secondTarget),
              new IrcEvent.UserNickChangedChannel(at, secondTarget, "sidecar", "renamed"),
              new IrcEvent.KickedFromChannel(at, secondTarget, "ops", "gone"),
              new IrcEvent.JoinedChannel(at, secondTarget)),
          lifecycle);
      assertEquals("quassel", service.currentNick("quassel").orElseThrow());
    } finally {
      service.shutdownNow();
      events.cancel();
    }
  }

  @Test
  void nativeDisplayKeepsHistoryAndTagObservationsBeforeLiveOrBacklogTranslation()
      throws Exception {
    ServerCatalog catalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe probe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake handshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec codec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    var channel = new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 2, -1, "#room");
    when(catalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(probe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(handshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of(11, channel)));
    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(catalog, connector, probe, handshake, codec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    try {
      connectAndAwaitEstablishedSession(service, events);
      long timestamp = 1_700_000_700L;
      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                  "BufferSyncer",
                  "global",
                  "setMarkerLine",
                  11,
                  101)));
      String liveRaw = "@+draft/reply=parent;label=native :alice!u@h PRIVMSG #room :live mixed";
      String backlogRaw = "@+draft/reply=parent :alice!u@h PRIVMSG #room :stored mixed";
      for (var message :
          List.of(
              new QuasselCoreDatastreamCodec.MessageValue(
                  101, timestamp, 7, 0, channel, "alice!u@h", liveRaw),
              new QuasselCoreDatastreamCodec.MessageValue(
                  102, timestamp + 1, 7, 0x80, channel, "alice!u@h", backlogRaw),
              new QuasselCoreDatastreamCodec.MessageValue(
                  103,
                  timestamp + 2,
                  7,
                  0x80,
                  channel,
                  "alice!u@h",
                  "@+typing=active :alice!u@h TAGMSG #room"))) {
        socket.writeInbound(encodeRpcCall(codec, "2displayMsg(Message)", List.of(message)));
      }
      socket.writeInbound(
          encodeRpcCall(
              codec,
              "2displayStatusMsg(QString,QString)",
              List.of("", "native-display-observations-complete")));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ServerResponseLine line
                  && line.message().contains("native-display-observations-complete"));
      List<IrcEvent> observed =
          events.values().stream()
              .map(ServerIrcEvent::event)
              .filter(
                  event ->
                      event instanceof IrcEvent.ReadMarkerObserved
                          || event instanceof IrcEvent.MessageReplyObserved
                          || event instanceof IrcEvent.Notice
                          || event instanceof IrcEvent.ChannelMessage
                          || event instanceof IrcEvent.ChannelAction
                          || event instanceof IrcEvent.ChatHistoryBatchReceived
                          || event instanceof IrcEvent.UserTypingObserved)
              .toList();
      assertEquals(
          List.of(
              "ReadMarkerObserved",
              "MessageReplyObserved",
              "Notice",
              "MessageReplyObserved",
              "ChatHistoryBatchReceived",
              "UserTypingObserved"),
          observed.stream().map(event -> event.getClass().getSimpleName()).toList());
      var marker = assertInstanceOf(IrcEvent.ReadMarkerObserved.class, observed.getFirst());
      assertEquals("#room", marker.target());
      assertEquals(
          Instant.ofEpochSecond(timestamp),
          Instant.parse(marker.marker().substring("timestamp=".length())));
      var notice = assertInstanceOf(IrcEvent.Notice.class, observed.get(2));
      assertEquals(Instant.ofEpochSecond(timestamp), notice.at());
      assertEquals("101", notice.messageId());
      assertEquals("live mixed", notice.text());
      assertEquals("native", notice.ircv3Tags().get("label"));
      assertEquals("parent", notice.ircv3Tags().get("draft/reply"));
      var batch = assertInstanceOf(IrcEvent.ChatHistoryBatchReceived.class, observed.get(4));
      assertEquals(1, batch.entries().size());
      var entry = batch.entries().getFirst();
      assertEquals(ChatHistoryEntry.Kind.ACTION, entry.kind());
      assertEquals("102", entry.messageId());
      assertEquals("#room", entry.target());
      assertEquals(backlogRaw, entry.text());
      assertEquals(Instant.ofEpochSecond(timestamp + 1), entry.at());
      var typing = assertInstanceOf(IrcEvent.UserTypingObserved.class, observed.getLast());
      assertEquals("#room", typing.target());
      assertEquals("active", typing.state());
    } finally {
      service.shutdownNow();
      events.cancel();
    }
  }

  @Test
  void typedDisplayMessagesMapToStructuredIrcEvents() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue chan =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#ircafe");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of(11, chan)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(message(1, 0x0020, 0, "quassel!u@h", "joined", 11, ""))));
    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(message(2, 0x0020, 0, "alice!u@h", "joined", 11, ""))));
    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(message(3, 0x0040, 0, "alice!u@h", "(bye)", 11, ""))));
    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(
                message(4, 0x0008, 0, "quassel!u@h", "quassel is now known as quassel2", 11, ""))));
    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(message(5, 0x4000, 0, "alice!u@h", "changed topic to \"new topic\"", 11, ""))));
    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(message(6, 0x0010, 0, "ops!u@h", "set mode +o alice", 11, ""))));
    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(message(7, 0x0100, 0, "ops!u@h", "kicked quassel2 (gone)", 11, ""))));
    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(message(8, 0x20000, 0, "ops!u@h", "invited you to #other", 11, ""))));

    events.awaitCount(14);

    assertInstanceOf(IrcEvent.JoinedChannel.class, events.values().get(3).event());
    IrcEvent.UserHostmaskObserved hostmaskObserved =
        assertInstanceOf(IrcEvent.UserHostmaskObserved.class, events.values().get(4).event());
    assertEquals("#ircafe", hostmaskObserved.channel());
    assertEquals("alice", hostmaskObserved.nick());
    assertEquals("alice!u@h", hostmaskObserved.hostmask());
    assertInstanceOf(IrcEvent.UserJoinedChannel.class, events.values().get(5).event());
    IrcEvent.UserHostmaskObserved partHostmaskObserved =
        assertInstanceOf(IrcEvent.UserHostmaskObserved.class, events.values().get(6).event());
    assertEquals("#ircafe", partHostmaskObserved.channel());
    assertEquals("alice", partHostmaskObserved.nick());
    assertEquals("alice!u@h", partHostmaskObserved.hostmask());
    assertInstanceOf(IrcEvent.UserPartedChannel.class, events.values().get(7).event());
    assertInstanceOf(IrcEvent.UserNickChangedChannel.class, events.values().get(8).event());
    IrcEvent.NickChanged nickChanged =
        assertInstanceOf(IrcEvent.NickChanged.class, events.values().get(9).event());
    assertEquals("quassel", nickChanged.oldNick());
    assertEquals("quassel2", nickChanged.newNick());
    IrcEvent.ChannelTopicUpdated topic =
        assertInstanceOf(IrcEvent.ChannelTopicUpdated.class, events.values().get(10).event());
    assertEquals("new topic", topic.topic());
    IrcEvent.ChannelModeObserved mode =
        assertInstanceOf(IrcEvent.ChannelModeObserved.class, events.values().get(11).event());
    assertEquals("+o alice", mode.details());
    assertEquals(IrcEvent.ChannelModeKind.DELTA, mode.kind());
    assertEquals(IrcEvent.ChannelModeProvenance.QUASSEL_DISPLAY_MESSAGE, mode.provenance());
    IrcEvent.KickedFromChannel kicked =
        assertInstanceOf(IrcEvent.KickedFromChannel.class, events.values().get(12).event());
    assertEquals("gone", kicked.reason());
    IrcEvent.InvitedToChannel invite =
        assertInstanceOf(IrcEvent.InvitedToChannel.class, events.values().get(13).event());
    assertEquals("#other", invite.channel());
    assertEquals("quassel2", service.currentNick("quassel").orElseThrow());
  }

  @Test
  void quitDisplayMessageEmitsHostmaskObservationBeforeQuitEvent() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue chan =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#ircafe");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of(11, chan)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(message(1, 0x0080, 0, "alice!u@h", "Quit: Ping timeout", 11, ""))));

    awaitEvent(events, ev -> ev instanceof IrcEvent.UserQuitChannel);

    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                ev ->
                    ev instanceof IrcEvent.UserHostmaskObserved hostmask
                        && "#ircafe".equals(hostmask.channel())
                        && "alice".equals(hostmask.nick())
                        && "alice!u@h".equals(hostmask.hostmask())));
    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                ev ->
                    ev instanceof IrcEvent.UserQuitChannel quit
                        && "#ircafe".equals(quit.channel())
                        && "alice".equals(quit.nick())
                        && "Quit: Ping timeout".equals(quit.reason())));
  }

  @Test
  void networkChannelRemovalAndReconnectKeepMembershipIsolated() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue chan =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#ircafe");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult(
                "quassel",
                1,
                List.of(1, 2),
                Map.of(
                    11,
                    chan,
                    22,
                    new QuasselCoreDatastreamCodec.BufferInfoValue(22, 2, 0x02, -1, "#ircafe"))));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    connectAndAwaitEstablishedSession(service, events);

    for (int networkId : List.of(1, 2)) {
      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                  "Network".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                  Integer.toString(networkId).getBytes(java.nio.charset.StandardCharsets.UTF_8),
                  "addIrcChannel".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                  "#ircafe")));
    }
    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                "Network".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "1".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "removeIrcChannel".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "#ircafe")));
    for (int networkId : List.of(2, 1)) {
      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                  "Network".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                  Integer.toString(networkId).getBytes(java.nio.charset.StandardCharsets.UTF_8),
                  "addIrcChannel".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                  "#ircafe")));
    }
    for (boolean connected : List.of(false, true)) {
      socket.writeInbound(
          encodeSignalProxyFrame(
              List.of(
                  QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                  "NetworkInfo".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                  "1".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                  "sync()".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                  Map.of("isConnected", connected))));
    }
    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayStatusMsg(QString,QString)",
            List.of("", "membership-isolation-complete")));
    awaitEvent(
        events,
        event ->
            event instanceof IrcEvent.ServerResponseLine line
                && line.message().contains("membership-isolation-complete"));
    assertEquals(
        List.of(
            "#ircafe{net:network-1}",
            "#ircafe{net:network-2}",
            "#ircafe{net:network-1}",
            "#ircafe{net:network-1}"),
        events.values().stream()
            .map(ServerIrcEvent::event)
            .filter(IrcEvent.JoinedChannel.class::isInstance)
            .map(IrcEvent.JoinedChannel.class::cast)
            .map(IrcEvent.JoinedChannel::channel)
            .toList());
    assertTrue(
        events.values().stream().noneMatch(event -> event.event() instanceof IrcEvent.LeftChannel));
  }

  @Test
  void networkAddIrcChannelSyncEmitsJoinedChannelAndDedupesDisplayJoin() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue chan =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#ircafe");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of(11, chan)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                "Network".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "1".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "addIrcChannel".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "#ircafe")));
    awaitEvent(events, ev -> ev instanceof IrcEvent.JoinedChannel);

    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(message(101, 0x0020, 0, "quassel!u@h", "joined", 11, ""))));
    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(message(102, 0x0001, 0, "alice!u@h", "hello", 11, ""))));

    awaitEvent(events, ev -> ev instanceof IrcEvent.ChannelMessage);

    long joinedCount =
        events.values().stream()
            .map(ServerIrcEvent::event)
            .filter(IrcEvent.JoinedChannel.class::isInstance)
            .count();
    assertEquals(1L, joinedCount);
    IrcEvent.JoinedChannel joined =
        (IrcEvent.JoinedChannel)
            events.values().stream()
                .map(ServerIrcEvent::event)
                .filter(IrcEvent.JoinedChannel.class::isInstance)
                .findFirst()
                .orElseThrow();
    assertEquals("#ircafe", joined.channel());
  }

  @Test
  void connectedNetworkStateHydratesJoinedChannelsFromKnownBuffers() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue channelBuffer =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#persisted");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult(
                "quassel", 1, List.of(1), Map.of(11, channelBuffer)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                "NetworkInfo".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "1".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "sync()".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Map.of("networkName", "libera", "isConnected", true))));

    awaitEvent(
        events,
        ev -> ev instanceof IrcEvent.JoinedChannel joined && "#persisted".equals(joined.channel()));
    long joinedCount =
        events.values().stream()
            .map(ServerIrcEvent::event)
            .filter(IrcEvent.JoinedChannel.class::isInstance)
            .count();
    assertEquals(1L, joinedCount);
  }

  @Test
  void reconnectingNetworkRehydratesJoinedChannelsFromKnownBuffers() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue channelBuffer =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#persisted");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult(
                "quassel", 1, List.of(1), Map.of(11, channelBuffer)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                "NetworkInfo".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "1".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "sync()".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Map.of("networkName", "libera", "isConnected", true))));
    awaitEvent(events, ev -> ev instanceof IrcEvent.JoinedChannel);

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                "NetworkInfo".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "1".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "sync()".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Map.of("networkName", "libera", "isConnected", false))));

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                "NetworkInfo".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "1".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "sync()".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Map.of("networkName", "libera", "isConnected", true))));

    long deadline = System.currentTimeMillis() + 2_000L;
    while (System.currentTimeMillis() < deadline) {
      long joinedCount =
          events.values().stream()
              .map(ServerIrcEvent::event)
              .filter(IrcEvent.JoinedChannel.class::isInstance)
              .count();
      if (joinedCount >= 2L) {
        return;
      }
      Thread.sleep(10L);
    }
    long joinedCount =
        events.values().stream()
            .map(ServerIrcEvent::event)
            .filter(IrcEvent.JoinedChannel.class::isInstance)
            .count();
    assertEquals(2L, joinedCount);
  }

  @Test
  void syncIrcUserAndIrcChannelStateEmitStructuredUserAndTopicEvents() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of()));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                "IrcUser".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "1/alice".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "sync()".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Map.of(
                    "nick", "alice",
                    "user", "auser",
                    "host", "example.net",
                    "realName", "Alice Liddell",
                    "account", "alice-account",
                    "away", true,
                    "awayMessage", "coffee"))));
    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                "IrcChannel".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "1/#ircafe".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "sync()".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Map.of("name", "#ircafe", "topic", "Topic from sync"))));

    awaitEvent(events, ev -> ev instanceof IrcEvent.ChannelTopicUpdated);

    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                ev ->
                    ev instanceof IrcEvent.UserHostChanged host
                        && "alice".equals(host.nick())
                        && "auser".equals(host.user())
                        && "example.net".equals(host.host())));
    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                ev ->
                    ev instanceof IrcEvent.UserSetNameObserved setName
                        && "alice".equals(setName.nick())
                        && "Alice Liddell".equals(setName.realName())));
    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                ev ->
                    ev instanceof IrcEvent.UserAccountStateObserved account
                        && "alice".equals(account.nick())
                        && IrcEvent.AccountState.LOGGED_IN == account.accountState()));
    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                ev ->
                    ev instanceof IrcEvent.UserAwayStateObserved away
                        && "alice".equals(away.nick())
                        && IrcEvent.AwayState.AWAY == away.awayState()));
    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                ev ->
                    ev instanceof IrcEvent.ChannelTopicUpdated topic
                        && "#ircafe".equals(topic.channel())
                        && "Topic from sync".equals(topic.topic())));
  }

  @ParameterizedTest
  @ValueSource(
      ints = {
        QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
        QuasselCoreDatastreamCodec.SIGNAL_PROXY_INIT_DATA
      })
  void nativeStateSnapshotsKeepUserEventOrderAndQualifyNewNetworks(int requestType)
      throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec codec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(authHandshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of()));
    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, codec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    TestSubscriber<ServerIrcEvent> stateEvents =
        service
            .events()
            .filter(
                envelope -> {
                  IrcEvent event = envelope.event();
                  return event instanceof IrcEvent.UserHostChanged
                      || event instanceof IrcEvent.UserSetNameObserved
                      || event instanceof IrcEvent.UserAccountStateObserved
                      || event instanceof IrcEvent.UserAwayStateObserved
                      || event instanceof IrcEvent.ChannelTopicUpdated;
                })
            .test();
    try {
      connectAndAwaitEstablishedSession(service, events);
      socket.writeInbound(
          encodeStateSnapshot(
              requestType,
              "IrcUser",
              "2/alice",
              Map.of(
                  "networkId",
                  2,
                  "networkName",
                  "second",
                  "nickname",
                  "alice",
                  "username",
                  "auser",
                  "hostname",
                  "example.net",
                  "real_name",
                  "Alice",
                  "accountName",
                  "",
                  "away",
                  "off",
                  "awayReason",
                  "coffee")));
      socket.writeInbound(
          encodeStateSnapshot(
              requestType,
              "IrcChannel",
              "3/#ircafe",
              Map.of(
                  "networkId",
                  3,
                  "networkName",
                  "third",
                  "channel",
                  "#ircafe",
                  "topicText",
                  "Third topic")));
      socket.writeInbound(
          encodeStateSnapshot(
              requestType,
              "IrcChannel",
              "2/#ircafe",
              Map.of("networkId", 2, "networkName", "second", "topicString", "Second topic")));
      socket.writeInbound(
          encodeRpcCall(
              codec,
              "2displayStatusMsg(QString,QString)",
              List.of("", "state-snapshots-complete")));
      awaitEvent(
          events,
          event ->
              event instanceof IrcEvent.ServerResponseLine line
                  && line.message().contains("state-snapshots-complete"));

      List<IrcEvent> translated = stateEvents.values().stream().map(ServerIrcEvent::event).toList();
      assertEquals(6, translated.size());
      var userAt = assertInstanceOf(IrcEvent.UserHostChanged.class, translated.getFirst()).at();
      assertEquals(
          List.of(
              new IrcEvent.UserHostChanged(userAt, "alice", "auser", "example.net"),
              new IrcEvent.UserSetNameObserved(
                  userAt, "alice", "Alice", IrcEvent.UserSetNameObserved.Source.SETNAME),
              new IrcEvent.UserAccountStateObserved(
                  userAt, "alice", IrcEvent.AccountState.LOGGED_OUT),
              new IrcEvent.UserAwayStateObserved(
                  userAt, "alice", IrcEvent.AwayState.HERE, "coffee"),
              new IrcEvent.ChannelTopicUpdated(
                  assertInstanceOf(IrcEvent.ChannelTopicUpdated.class, translated.get(4)).at(),
                  "#ircafe{net:third}",
                  "Third topic"),
              new IrcEvent.ChannelTopicUpdated(
                  assertInstanceOf(IrcEvent.ChannelTopicUpdated.class, translated.get(5)).at(),
                  "#ircafe{net:second}",
                  "Second topic")),
          translated);
      assertTrue(
          stateEvents.values().stream()
              .allMatch(envelope -> "quassel".equals(envelope.serverId())));
      assertTrue(
          service.quasselCoreNetworks("quassel").stream()
              .anyMatch(
                  network -> network.networkId() == 2 && "second".equals(network.networkName())));
      assertTrue(
          service.quasselCoreNetworks("quassel").stream()
              .anyMatch(
                  network -> network.networkId() == 3 && "third".equals(network.networkName())));
    } finally {
      service.shutdownNow();
      stateEvents.cancel();
      events.cancel();
    }
  }

  @Test
  void backlogFlagDisplayMessageBridgesToChatHistoryBatch() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue chan =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#ircafe");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of(11, chan)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(message(91, 0x0001, 0x80, "alice!u@h", "historic line", 11, ""))));

    events.awaitCount(4);
    IrcEvent.ChatHistoryBatchReceived batch =
        assertInstanceOf(IrcEvent.ChatHistoryBatchReceived.class, events.values().get(3).event());
    assertEquals("#ircafe", batch.target());
    assertEquals(1, batch.entries().size());
    assertEquals("historic line", batch.entries().get(0).text());
  }

  @Test
  void statusBufferNoticeUsesCanonicalStatusTarget() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue statusWithUnexpectedName =
        new QuasselCoreDatastreamCodec.BufferInfoValue(3, 1, 0x01, -1, "title");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult(
                "quassel", 1, List.of(1), Map.of(3, statusWithUnexpectedName)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(
                new QuasselCoreDatastreamCodec.MessageValue(
                    902L,
                    TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis()),
                    0x0002,
                    0,
                    statusWithUnexpectedName,
                    "server",
                    "Last login from: user@host"))));

    events.awaitCount(4);
    IrcEvent.Notice notice =
        assertInstanceOf(IrcEvent.Notice.class, events.values().get(3).event());
    assertEquals("status", notice.target());
    assertEquals("server", notice.from());
  }

  @Test
  void backlogStatusBufferNoticeUsesCanonicalStatusTarget() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue statusWithUnexpectedName =
        new QuasselCoreDatastreamCodec.BufferInfoValue(3, 1, 0x01, -1, "title");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult(
                "quassel", 1, List.of(1), Map.of(3, statusWithUnexpectedName)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(
                new QuasselCoreDatastreamCodec.MessageValue(
                    903L,
                    TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis()),
                    0x0002,
                    0x80,
                    statusWithUnexpectedName,
                    "server",
                    "Last login from: user@host"))));

    events.awaitCount(4);
    IrcEvent.ChatHistoryBatchReceived batch =
        assertInstanceOf(IrcEvent.ChatHistoryBatchReceived.class, events.values().get(3).event());
    assertEquals("status", batch.target());
    assertEquals(1, batch.entries().size());
    assertEquals(ChatHistoryEntry.Kind.NOTICE, batch.entries().get(0).kind());
    assertEquals("status", batch.entries().get(0).target());
    assertEquals("server", batch.entries().get(0).from());
  }

  @Test
  void connectFailureEmitsErrorAndDisconnectedEvents() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = mock(QuasselCoreDatastreamCodec.class);
    IrcProperties.Server server = server();

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenThrow(new IOException("connection refused"));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    service.connect("quassel").blockingAwait();
    events.awaitCount(3);

    assertEquals(3, events.values().size());
    assertInstanceOf(IrcEvent.Connecting.class, events.values().get(0).event());
    IrcEvent.Error error = assertInstanceOf(IrcEvent.Error.class, events.values().get(1).event());
    assertTrue(error.message().contains("connection refused"));
    IrcEvent.Disconnected disconnected =
        assertInstanceOf(IrcEvent.Disconnected.class, events.values().get(2).event());
    assertTrue(disconnected.reason().contains("connection refused"));
  }

  @Test
  void coreSetupRequiredEmitsFeatureMarkerAndDoesNotScheduleReconnect() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenThrow(
            new QuasselCoreAuthHandshake.CoreSetupRequiredException(
                "Quassel Core setup is required before login", Map.of("Configured", false)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    service.connect("quassel").blockingAwait();
    awaitEvent(
        events,
        ev ->
            ev instanceof IrcEvent.ConnectionFeaturesUpdated updated
                && updated.source().startsWith("quassel-phase=setup-required"));

    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                ev ->
                    ev instanceof IrcEvent.ConnectionFeaturesUpdated updated
                        && updated.source().startsWith("quassel-phase=setup-required")),
        "expected setup-required feature marker");
    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .noneMatch(ev -> ev instanceof IrcEvent.Reconnecting),
        "setup-required should not enter reconnect loop");
    assertTrue(service.backendAvailabilityReason("quassel").toLowerCase().contains("setup"));
  }

  @Test
  void connectFailureSchedulesReconnectWhenPolicyIsEnabled() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    IrcProperties props =
        new IrcProperties(
            new IrcProperties.Client(
                "IRCafe", new IrcProperties.Reconnect(true, 10, 10, 2.0, 0.0, 2), null, null, null),
            List.of(server));

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(serverCatalog.containsId("quassel")).thenReturn(true);
    when(connector.connect(server)).thenThrow(new IOException("first failure")).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1), Map.of()));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec, props);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    service.connect("quassel").blockingAwait();
    awaitEvent(events, ev -> ev instanceof IrcEvent.Reconnecting);

    assertTrue(
        events.values().stream().anyMatch(sev -> sev.event() instanceof IrcEvent.Reconnecting),
        "expected reconnect lifecycle event after connect failure");
    verify(connector, org.mockito.Mockito.timeout(1_000L).times(2)).connect(server);
    service.disconnect("quassel").blockingAwait();
  }

  @Test
  void inboundMessageHintRoutesDuplicateChannelNameToObservedNetwork() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec =
        org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue net1Buffer =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#dupe");
    QuasselCoreDatastreamCodec.BufferInfoValue net2Buffer =
        new QuasselCoreDatastreamCodec.BufferInfoValue(22, 2, 0x02, -1, "#dupe");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult(
                "quassel", 1, List.of(1, 2), Map.of(11, net1Buffer, 22, net2Buffer)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    connectAndAwaitEstablishedSession(service, events);

    QuasselCoreDatastreamCodec.MessageValue net2Inbound =
        new QuasselCoreDatastreamCodec.MessageValue(
            1001L,
            TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis()),
            0x0001,
            0,
            new QuasselCoreDatastreamCodec.BufferInfoValue(22, 2, 0x02, -1, ""),
            "alice!u@h",
            "hello from network 2");
    socket.writeInbound(
        encodeRpcCall(datastreamCodec, "2displayMsg(Message)", List.of(net2Inbound)));
    awaitEvent(
        events,
        ev -> ev instanceof IrcEvent.ChannelMessage message && "1001".equals(message.messageId()));

    // A later buffer snapshot seeds defaults but must not replace the observed network hint.
    socket.writeInbound(
        encodeRpcCall(datastreamCodec, "2bufferInfoUpdated(BufferInfo)", List.of(net1Buffer)));
    var heartbeat = QuasselCoreDatastreamCodec.utcDateTimeFromEpochMs(1_700_000_000_000L);
    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(QuasselCoreDatastreamCodec.SIGNAL_PROXY_HEARTBEAT, heartbeat)));
    verify(datastreamCodec, org.mockito.Mockito.timeout(1_000L))
        .writeSignalProxyHeartBeatReply(socket.getOutputStream(), heartbeat);

    service.sendToChannel("quassel", "#dupe", "reply").blockingAwait();

    verify(datastreamCodec)
        .writeSignalProxyRpcCall(
            socket.getOutputStream(),
            "2sendInput(BufferInfo,QString)",
            List.of(net2Buffer, "reply"));
    service.sendToChannel("quassel", "#dupe{net:unknown}", "unknown token reply").blockingAwait();
    verify(datastreamCodec)
        .writeSignalProxyRpcCall(
            socket.getOutputStream(),
            "2sendInput(BufferInfo,QString)",
            List.of(net2Buffer, "unknown token reply"));
    service.sendToChannel("quassel", "#dupe{net:network-1}", "explicit reply").blockingAwait();
    verify(datastreamCodec)
        .writeSignalProxyRpcCall(
            socket.getOutputStream(),
            "2sendInput(BufferInfo,QString)",
            List.of(net1Buffer, "explicit reply"));
    service.disconnect("quassel").blockingAwait();
  }

  @ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(strings = {"request", "rpc"})
  void removingANetworkDiscardsHintsForTargetsWithoutKnownBuffers(String removal) throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec codec = org.mockito.Mockito.spy(new QuasselCoreDatastreamCodec());
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0));
    when(authHandshake.authenticate(socket, server))
        .thenReturn(new QuasselCoreAuthHandshake.AuthResult("quassel", 1, List.of(1, 2), Map.of()));
    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, codec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();
    CountDownLatch removed = new CountDownLatch(1);
    var removalSubscription =
        service
            .quasselCoreNetworkEvents()
            .filter(event -> "forget-known-network".equals(event.source()))
            .subscribe(event -> removed.countDown());
    try {
      connectAndAwaitEstablishedSession(service, events);
      service.sendToChannel("quassel", "#fresh{net:network-2}", "before removal").blockingAwait();
      verify(codec)
          .writeSignalProxyRpcCall(
              socket.getOutputStream(),
              "2sendInput(BufferInfo,QString)",
              List.of(
                  new QuasselCoreDatastreamCodec.BufferInfoValue(-1, 2, 0x02, -1, "#fresh"),
                  "before removal"));
      if ("request".equals(removal)) {
        service.quasselCoreRemoveNetwork("quassel", "2").blockingAwait();
      } else {
        socket.writeInbound(
            encodeRpcCall(
                codec,
                "2networkRemoved(NetworkId)",
                List.of(new QuasselCoreDatastreamCodec.UserTypeValue("NetworkId", 2))));
      }
      assertTrue(removed.await(2, TimeUnit.SECONDS));
      service.sendToChannel("quassel", "#fresh", "after removal").blockingAwait();
      verify(codec)
          .writeSignalProxyRpcCall(
              socket.getOutputStream(),
              "2sendInput(BufferInfo,QString)",
              List.of(
                  new QuasselCoreDatastreamCodec.BufferInfoValue(-1, 1, 0x02, -1, "#fresh"),
                  "after removal"));
    } finally {
      removalSubscription.dispose();
      events.cancel();
      service.shutdownNow();
    }
  }

  @Test
  void networkScopedNickStateDrivesSelfJoinDetectionForNonPrimaryNetwork() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection probeSelection =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);
    QuasselCoreDatastreamCodec.BufferInfoValue net1Buffer =
        new QuasselCoreDatastreamCodec.BufferInfoValue(11, 1, 0x02, -1, "#one");
    QuasselCoreDatastreamCodec.BufferInfoValue net2Buffer =
        new QuasselCoreDatastreamCodec.BufferInfoValue(22, 2, 0x02, -1, "#two");

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket)).thenReturn(probeSelection);
    when(authHandshake.authenticate(socket, server))
        .thenReturn(
            new QuasselCoreAuthHandshake.AuthResult(
                "quassel", 1, List.of(1, 2), Map.of(11, net1Buffer, 22, net2Buffer)));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    connectAndAwaitEstablishedSession(service, events);

    socket.writeInbound(
        encodeSignalProxyFrame(
            List.of(
                QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC,
                "Network".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "2".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "sync()".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Map.of("myNick", "sidecar"))));

    socket.writeInbound(
        encodeRpcCall(
            datastreamCodec,
            "2displayMsg(Message)",
            List.of(
                new QuasselCoreDatastreamCodec.MessageValue(
                    99L,
                    TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis()),
                    0x0020,
                    0,
                    new QuasselCoreDatastreamCodec.BufferInfoValue(22, 2, 0x02, -1, "#two"),
                    "sidecar!u@h",
                    "joined"))));

    events.awaitCount(6);
    assertTrue(
        events.values().stream()
            .map(ServerIrcEvent::event)
            .anyMatch(
                ev ->
                    ev instanceof IrcEvent.JoinedChannel joined
                        && "#two{net:network-2}".equals(joined.channel())),
        "expected network-scoped self nick to map JOIN to JoinedChannel");
    assertEquals("quassel", service.currentNick("quassel").orElseThrow());
  }

  @Test
  void unsupportedProtocolSelectionEmitsErrorAndDisconnects() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = mock(QuasselCoreDatastreamCodec.class);
    IrcProperties.Server server = server();
    BlockingSocket socket = new BlockingSocket();

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(socket);
    when(protocolProbe.negotiate(socket))
        .thenReturn(
            new QuasselCoreProtocolProbe.ProbeSelection(
                0x00000001, QuasselCoreProtocolProbe.PROTOCOL_LEGACY, 0, 0));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    service.connect("quassel").blockingAwait();
    events.awaitCount(3);

    assertInstanceOf(IrcEvent.Connecting.class, events.values().get(0).event());
    IrcEvent.Error err = assertInstanceOf(IrcEvent.Error.class, events.values().get(1).event());
    assertTrue(err.message().contains("unsupported protocol"));
    IrcEvent.Disconnected disconnected =
        assertInstanceOf(IrcEvent.Disconnected.class, events.values().get(2).event());
    assertTrue(disconnected.reason().contains("unsupported protocol"));
  }

  @Test
  void setupRequiredStateIsExposedAndSubmitSetupInvokesHandshake() throws Exception {
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    QuasselCoreSocketConnector connector = mock(QuasselCoreSocketConnector.class);
    QuasselCoreProtocolProbe protocolProbe = mock(QuasselCoreProtocolProbe.class);
    QuasselCoreAuthHandshake authHandshake = mock(QuasselCoreAuthHandshake.class);
    QuasselCoreDatastreamCodec datastreamCodec = new QuasselCoreDatastreamCodec();
    IrcProperties.Server server = server();
    BlockingSocket connectSocket = new BlockingSocket();
    BlockingSocket setupSocket = new BlockingSocket();
    QuasselCoreProtocolProbe.ProbeSelection datastreamProbe =
        new QuasselCoreProtocolProbe.ProbeSelection(
            0x00000002, QuasselCoreProtocolProbe.PROTOCOL_DATASTREAM, 0, 0);

    Map<String, Object> setupFields =
        Map.of(
            "BackendInfo",
                List.of(Map.of("BackendId", "SQLite"), Map.of("BackendId", "PostgreSQL")),
            "AuthenticatorInfo", List.of(Map.of("AuthenticatorId", "Database")));

    when(serverCatalog.require("quassel")).thenReturn(server);
    when(connector.connect(server)).thenReturn(connectSocket, setupSocket);
    when(protocolProbe.negotiate(connectSocket)).thenReturn(datastreamProbe);
    when(protocolProbe.negotiate(setupSocket)).thenReturn(datastreamProbe);
    when(authHandshake.authenticate(connectSocket, server))
        .thenThrow(
            new QuasselCoreAuthHandshake.CoreSetupRequiredException("setup required", setupFields));

    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            serverCatalog, connector, protocolProbe, authHandshake, datastreamCodec);
    TestSubscriber<ServerIrcEvent> events = service.events().test();

    service.connect("quassel").blockingAwait();
    awaitCondition(() -> service.isQuasselCoreSetupPending("quassel"));

    assertTrue(service.isQuasselCoreSetupPending("quassel"));
    QuasselCoreControlPort.QuasselCoreSetupPrompt prompt =
        service.quasselCoreSetupPrompt("quassel").orElseThrow();
    assertTrue(prompt.storageBackends().contains("SQLite"));
    assertTrue(prompt.authenticators().contains("Database"));

    QuasselCoreControlPort.QuasselCoreSetupRequest request =
        new QuasselCoreControlPort.QuasselCoreSetupRequest(
            "admin", "secret", "SQLite", "Database", Map.of(), Map.of());
    service.submitQuasselCoreSetup("quassel", request).blockingAwait();

    ArgumentCaptor<QuasselCoreAuthHandshake.CoreSetupRequest> setupCaptor =
        ArgumentCaptor.forClass(QuasselCoreAuthHandshake.CoreSetupRequest.class);
    verify(authHandshake).performCoreSetup(eq(setupSocket), setupCaptor.capture());
    assertEquals("admin", setupCaptor.getValue().adminUser());
    assertEquals("SQLite", setupCaptor.getValue().storageBackend());
    assertFalse(service.isQuasselCoreSetupPending("quassel"));
  }

  @Test
  void sendOperationsReturnBackendUnavailableWhenSessionIsNotEstablished() {
    QuasselCoreIrcClientService service =
        QuasselRuntimeTestFixtures.service(
            mock(ServerCatalog.class),
            mock(QuasselCoreSocketConnector.class),
            mock(QuasselCoreProtocolProbe.class),
            mock(QuasselCoreAuthHandshake.class),
            mock(QuasselCoreDatastreamCodec.class));

    BackendNotAvailableException err =
        assertThrows(
            BackendNotAvailableException.class,
            () -> service.sendToChannel("quassel", "#chan", "hello").blockingAwait());
    assertEquals("quassel-core", err.backendId());
    assertEquals("send message to channel", err.operation());
    assertEquals("quassel", err.serverId());
  }

  private static IrcProperties.Server server() {
    return IrcPropertiesTestFixtures.serverBuilder("quassel")
        .host("irc.example.net")
        .port(4242)
        .tls(false)
        .nick("quassel")
        .login("quassel")
        .realName("Quassel Test")
        .backend(IrcProperties.Server.Backend.QUASSEL_CORE)
        .build();
  }

  private static void awaitEvent(
      TestSubscriber<ServerIrcEvent> events, Predicate<IrcEvent> predicate) throws Exception {
    awaitCondition(() -> events.values().stream().map(ServerIrcEvent::event).anyMatch(predicate));
  }

  private static byte[] encodeRpcCall(
      QuasselCoreDatastreamCodec codec, String slotName, List<Object> params) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    codec.writeSignalProxyRpcCall(out, slotName, params);
    return out.toByteArray();
  }

  private static byte[] encodeStateSnapshot(
      int requestType, String className, String objectName, Map<String, Object> state)
      throws IOException {
    ArrayList<Object> items =
        new ArrayList<>(
            List.of(
                requestType,
                className.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                objectName.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    if (requestType == QuasselCoreDatastreamCodec.SIGNAL_PROXY_SYNC) {
      items.add("sync()".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    items.add(state);
    return encodeSignalProxyFrame(items);
  }

  private static byte[] encodeSignalProxyFrame(List<Object> payloadItems) throws IOException {
    byte[] payload = QuasselCoreDatastreamCodec.encodeSignalProxyPayload(payloadItems);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    out.write((payload.length >>> 24) & 0xff);
    out.write((payload.length >>> 16) & 0xff);
    out.write((payload.length >>> 8) & 0xff);
    out.write(payload.length & 0xff);
    out.write(payload);
    return out.toByteArray();
  }

  private static QuasselCoreDatastreamCodec.MessageValue message(
      long messageId,
      int typeBits,
      int flags,
      String sender,
      String content,
      int bufferId,
      String bufferName) {
    return new QuasselCoreDatastreamCodec.MessageValue(
        messageId,
        TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis()),
        typeBits,
        flags,
        new QuasselCoreDatastreamCodec.BufferInfoValue(bufferId, 1, 0x02, -1, bufferName),
        sender,
        content);
  }

  private static void connectAndAwaitEstablishedSession(
      QuasselCoreIrcClientService service, TestSubscriber<ServerIrcEvent> events)
      throws InterruptedException {
    service.connect("quassel").blockingAwait();
    events.awaitCount(3);
    // Protocol negotiation is reported before the asynchronous session handshake completes.
    awaitEstablishedSession(service, "quassel");
  }

  private static void awaitEstablishedSession(QuasselCoreIrcClientService service, String serverId)
      throws InterruptedException {
    awaitCondition(() -> service.hasEstablishedQuasselCoreSession(serverId));
  }

  private static void awaitCondition(BooleanSupplier condition) throws InterruptedException {
    long deadline = System.currentTimeMillis() + ASYNC_WAIT_LIMIT_MS;
    while (!condition.getAsBoolean() && System.currentTimeMillis() < deadline) {
      Thread.sleep(10L);
    }
    assertTrue(condition.getAsBoolean());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  @Timeout(10)
  void testSocketStaysReadableAfterInboundWriterTerminates(boolean virtual) throws Exception {
    try (var readers = Executors.newSingleThreadExecutor()) {
      try (BlockingSocket socket = new BlockingSocket()) {
        writeFromTerminatingThread(socket, new byte[] {42}, virtual);
        assertEquals(42, socket.getInputStream().read());
        assertFalse(socket.isClosed());

        var readStarted = new CountDownLatch(1);
        var nextByte =
            readers.submit(
                () -> {
                  readStarted.countDown();
                  return socket.getInputStream().read();
                });
        assertTrue(readStarted.await(2, TimeUnit.SECONDS));
        assertThrows(TimeoutException.class, () -> nextByte.get(100, TimeUnit.MILLISECONDS));

        writeFromTerminatingThread(socket, new byte[] {43}, virtual);
        assertEquals(43, nextByte.get(2, TimeUnit.SECONDS));
        socket.endInbound();
        assertEquals(-1, socket.getInputStream().read());
      }
    }
  }

  private static void writeFromTerminatingThread(
      BlockingSocket socket, byte[] frame, boolean virtual) throws Exception {
    var write =
        new FutureTask<Void>(
            () -> {
              socket.writeInbound(frame);
              return null;
            });
    Thread writer = virtual ? Thread.ofVirtual().start(write) : Thread.ofPlatform().start(write);
    writer.join(2_000L);
    assertFalse(writer.isAlive());
    write.get(2, TimeUnit.SECONDS);
  }

  private static final class BlockingSocket extends Socket {
    private final QuasselCoreTestInputStream input = new QuasselCoreTestInputStream(1_024);
    private final ByteArrayOutputStream output = new ByteArrayOutputStream();
    private final CountDownLatch closeStarted = new CountDownLatch(1);
    private volatile boolean closed;
    private volatile CountDownLatch closeRelease;

    @Override
    public InputStream getInputStream() {
      return input;
    }

    @Override
    public OutputStream getOutputStream() {
      return output;
    }

    @Override
    public synchronized void close() throws IOException {
      if (closed) return;
      closed = true;
      input.close();
      closeStarted.countDown();
      CountDownLatch release = closeRelease;
      if (release != null) {
        try {
          if (!release.await(2, TimeUnit.SECONDS)) {
            throw new IOException("Timed out waiting for test socket close release");
          }
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          throw new IOException("Interrupted while closing test socket", e);
        }
      }
    }

    @Override
    public boolean isClosed() {
      return closed;
    }

    private void writeInbound(byte[] frame) throws IOException {
      input.writeFrame(frame);
    }

    private void endInbound() throws IOException {
      input.endInbound();
    }

    private void delayCloseReturnUntil(CountDownLatch release) {
      closeRelease = Objects.requireNonNull(release, "release");
    }

    private boolean awaitCloseStarted() throws InterruptedException {
      return closeStarted.await(2, TimeUnit.SECONDS);
    }
  }
}

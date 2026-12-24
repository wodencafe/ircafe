package cafe.woden.ircclient.irc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.config.IrcPropertiesTestFixtures;
import cafe.woden.ircclient.config.api.InstalledPluginsPort;
import cafe.woden.ircclient.config.servers.ServerCatalog;
import cafe.woden.ircclient.irc.backend.BackendRoutingIrcClientService;
import cafe.woden.ircclient.irc.backend.IrcBackendRuntimeClientService;
import cafe.woden.ircclient.irc.client.IrcClientService;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.processors.PublishProcessor;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

@SpringJUnitConfig
@ContextConfiguration(
    classes = BackendRoutingIrcClientServiceSpringIntegrationTest.TestConfig.class)
class BackendRoutingIrcClientServiceSpringIntegrationTest {

  private final ApplicationContext applicationContext;
  private final IrcClientService ircClientService;
  private final IrcBackendRuntimeClientService ircBackend;
  private final IrcBackendRuntimeClientService quasselBackend;
  private final IrcBackendRuntimeClientService matrixBackend;
  private final BackendStreamHandle ircStream;
  private final BackendStreamHandle quasselStream;
  private final BackendStreamHandle matrixStream;
  private final Map<String, IrcProperties.Server> testServersById;

  BackendRoutingIrcClientServiceSpringIntegrationTest(
      ApplicationContext applicationContext,
      @Qualifier("ircClientService") IrcClientService ircClientService,
      @Qualifier("ircBackendService") IrcBackendRuntimeClientService ircBackend,
      @Qualifier("quasselBackendService") IrcBackendRuntimeClientService quasselBackend,
      @Qualifier("matrixBackendService") IrcBackendRuntimeClientService matrixBackend,
      @Qualifier("ircBackendStream") BackendStreamHandle ircStream,
      @Qualifier("quasselBackendStream") BackendStreamHandle quasselStream,
      @Qualifier("matrixBackendStream") BackendStreamHandle matrixStream,
      @Qualifier("testServersById") Map<String, IrcProperties.Server> testServersById) {
    this.applicationContext = applicationContext;
    this.ircClientService = ircClientService;
    this.ircBackend = ircBackend;
    this.quasselBackend = quasselBackend;
    this.matrixBackend = matrixBackend;
    this.ircStream = ircStream;
    this.quasselStream = quasselStream;
    this.matrixStream = matrixStream;
    this.testServersById = testServersById;
  }

  @BeforeEach
  void resetMocksAndServers() {
    clearInvocations(ircBackend, quasselBackend, matrixBackend);
    testServersById.clear();
    testServersById.put("irc", server("irc", IrcProperties.Server.Backend.IRC));
    testServersById.put("quassel", server("quassel", IrcProperties.Server.Backend.QUASSEL_CORE));
    testServersById.put("matrix", server("matrix", IrcProperties.Server.Backend.MATRIX));
    testServersById.put("hybrid", server("hybrid", IrcProperties.Server.Backend.IRC));
  }

  @Test
  void wiringExposesRoutingBeanAndAllBackendBeans() {
    Object bean = applicationContext.getBean("ircClientService");

    assertTrue(bean instanceof BackendRoutingIrcClientService);
    assertSame(bean, ircClientService);
    assertEquals(3, applicationContext.getBeansOfType(IrcBackendRuntimeClientService.class).size());
  }

  @Test
  void connectUsesConfiguredBackendAndDisconnectUsesActiveOwnership() {
    ircClientService.connect("quassel").blockingAwait();
    verify(quasselBackend).connect("quassel");
    verify(ircBackend, never()).connect("quassel");

    // Simulate live config mutation after connect; disconnect should still use active owner.
    testServersById.put("quassel", server("quassel", IrcProperties.Server.Backend.IRC));
    ircClientService.disconnect("quassel").blockingAwait();

    verify(quasselBackend).disconnect("quassel");
    verify(ircBackend, never()).disconnect("quassel");
  }

  @Test
  void backendOwnershipFollowsReplayEventsAndClearsAfterDisconnected() {
    var events = ircClientService.events().test();

    quasselStream
        .processor()
        .onNext(
            new ServerIrcEvent(
                "hybrid", new IrcEvent.Connected(Instant.now(), "irc.example.net", 6697, "nick")));
    events.awaitCount(1).assertValueCount(1);

    ircClientService.sendRaw("hybrid", "PING :one").blockingAwait();
    verify(quasselBackend).sendRaw("hybrid", "PING :one");
    verify(ircBackend, never()).sendRaw("hybrid", "PING :one");

    quasselStream
        .processor()
        .onNext(new ServerIrcEvent("hybrid", new IrcEvent.Disconnected(Instant.now(), "bye")));
    events.awaitCount(2).assertValueCount(2);

    ircClientService.sendRaw("hybrid", "PING :two").blockingAwait();
    verify(ircBackend).sendRaw("hybrid", "PING :two");
  }

  @Test
  void matrixOwnershipFollowsReplayEventsAndClearsAfterDisconnected() {
    var events = ircClientService.events().test();

    matrixStream
        .processor()
        .onNext(
            new ServerIrcEvent(
                "hybrid", new IrcEvent.Connected(Instant.now(), "matrix.example.net", 443, "u")));
    events.awaitCount(1).assertValueCount(1);

    ircClientService.sendRaw("hybrid", "PING :matrix-one").blockingAwait();
    verify(matrixBackend).sendRaw("hybrid", "PING :matrix-one");
    verify(ircBackend, never()).sendRaw("hybrid", "PING :matrix-one");
    verify(quasselBackend, never()).sendRaw("hybrid", "PING :matrix-one");

    matrixStream
        .processor()
        .onNext(new ServerIrcEvent("hybrid", new IrcEvent.Disconnected(Instant.now(), "bye")));
    events.awaitCount(2).assertValueCount(2);

    ircClientService.sendRaw("hybrid", "PING :matrix-two").blockingAwait();
    verify(ircBackend).sendRaw("hybrid", "PING :matrix-two");
  }

  @Test
  void unknownServerFallsBackToIrcBackend() {
    ircClientService.sendRaw("missing", "PING :fallback").blockingAwait();

    verify(ircBackend).sendRaw("missing", "PING :fallback");
    verify(quasselBackend, never()).sendRaw("missing", "PING :fallback");
    verify(matrixBackend, never()).sendRaw("missing", "PING :fallback");
  }

  @Test
  void matrixServerRoutesToMatrixBackend() {
    ircClientService.connect("matrix").blockingAwait();
    verify(matrixBackend).connect("matrix");
    verify(ircBackend, never()).connect("matrix");
    verify(quasselBackend, never()).connect("matrix");

    ircClientService.sendRaw("matrix", "PING :matrix").blockingAwait();
    verify(matrixBackend).sendRaw("matrix", "PING :matrix");
    verify(ircBackend, never()).sendRaw("matrix", "PING :matrix");
    verify(quasselBackend, never()).sendRaw("matrix", "PING :matrix");
  }

  @TestConfiguration
  @Import(BackendRoutingIrcClientService.class)
  static class TestConfig {

    @Bean("testServersById")
    Map<String, IrcProperties.Server> testServersById() {
      return new ConcurrentHashMap<>();
    }

    @Bean
    ServerCatalog serverCatalog(
        @Qualifier("testServersById") Map<String, IrcProperties.Server> servers) {
      ServerCatalog catalog = mock(ServerCatalog.class);
      when(catalog.find(anyString()))
          .thenAnswer(
              invocation -> {
                String sid = normalizeServerId(invocation.getArgument(0));
                if (sid.isEmpty()) return Optional.empty();
                return Optional.ofNullable(servers.get(sid));
              });
      when(catalog.containsId(anyString()))
          .thenAnswer(
              invocation -> {
                String sid = normalizeServerId(invocation.getArgument(0));
                return !sid.isEmpty() && servers.containsKey(sid);
              });
      when(catalog.require(anyString()))
          .thenAnswer(
              invocation -> {
                String sid = normalizeServerId(invocation.getArgument(0));
                IrcProperties.Server server = sid.isEmpty() ? null : servers.get(sid);
                if (server == null) {
                  throw new IllegalArgumentException("Unknown server id: " + sid);
                }
                return server;
              });
      return catalog;
    }

    @Bean
    InstalledPluginsPort installedPluginsPort() {
      InstalledPluginsPort installedPlugins = mock(InstalledPluginsPort.class);
      when(installedPlugins.loadInstalledServices(
              eq(cafe.woden.ircclient.irc.backend.spi.IrcBackendClientService.class),
              org.mockito.ArgumentMatchers
                  .<List<cafe.woden.ircclient.irc.backend.spi.IrcBackendClientService>>any()))
          .thenAnswer(invocation -> invocation.getArgument(1));
      return installedPlugins;
    }

    @Bean("ircBackendStream")
    BackendStreamHandle ircBackendStream() {
      return new BackendStreamHandle(PublishProcessor.create());
    }

    @Bean("quasselBackendStream")
    BackendStreamHandle quasselBackendStream() {
      return new BackendStreamHandle(PublishProcessor.create());
    }

    @Bean("matrixBackendStream")
    BackendStreamHandle matrixBackendStream() {
      return new BackendStreamHandle(PublishProcessor.create());
    }

    @Bean("ircBackendService")
    IrcBackendRuntimeClientService ircBackendService(
        @Qualifier("ircBackendStream") BackendStreamHandle stream) {
      return createBackend(IrcProperties.Server.Backend.IRC, stream);
    }

    @Bean("quasselBackendService")
    IrcBackendRuntimeClientService quasselBackendService(
        @Qualifier("quasselBackendStream") BackendStreamHandle stream) {
      return createBackend(IrcProperties.Server.Backend.QUASSEL_CORE, stream);
    }

    @Bean("matrixBackendService")
    IrcBackendRuntimeClientService matrixBackendService(
        @Qualifier("matrixBackendStream") BackendStreamHandle stream) {
      return createBackend(IrcProperties.Server.Backend.MATRIX, stream);
    }

    private static IrcBackendRuntimeClientService createBackend(
        IrcProperties.Server.Backend backendType, BackendStreamHandle stream) {
      IrcBackendRuntimeClientService backend = mock(IrcBackendRuntimeClientService.class);
      when(backend.backendId()).thenReturn(backendIdFor(backendType));
      when(backend.events()).thenReturn(stream.processor().onBackpressureBuffer());

      when(backend.connect(anyString())).thenReturn(Completable.complete());
      when(backend.disconnect(anyString())).thenReturn(Completable.complete());
      when(backend.disconnect(anyString(), anyString())).thenReturn(Completable.complete());
      when(backend.sendRaw(anyString(), anyString())).thenReturn(Completable.complete());

      return backend;
    }

    private static String backendIdFor(IrcProperties.Server.Backend backendType) {
      return switch (backendType) {
        case IRC -> "irc";
        case MATRIX -> "matrix";
        case QUASSEL_CORE -> "quassel-core";
      };
    }

    private static String normalizeServerId(String serverId) {
      return java.util.Objects.toString(serverId, "").trim();
    }
  }

  record BackendStreamHandle(PublishProcessor<ServerIrcEvent> processor) {}

  private static IrcProperties.Server server(String id, IrcProperties.Server.Backend backend) {
    return IrcPropertiesTestFixtures.serverBuilder(id)
        .nick("tester")
        .login("tester")
        .realName("Tester")
        .backend(backend)
        .build();
  }
}

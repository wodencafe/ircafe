package cafe.woden.ircclient.app;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.BackendAvailabilityReasonFormatter;
import cafe.woden.ircclient.app.api.TrayNotificationsPort;
import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.app.core.ConnectionCoordinator;
import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.config.IrcPropertiesTestFixtures;
import cafe.woden.ircclient.config.IrcPropertiesTestFixtures.ServerBuilder;
import cafe.woden.ircclient.config.api.ConnectionRuntimeConfigPort;
import cafe.woden.ircclient.config.properties.LogProperties;
import cafe.woden.ircclient.config.servers.ServerCatalog;
import cafe.woden.ircclient.config.servers.ServerRegistry;
import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.irc.adapter.IrcConnectionLifecyclePortAdapter;
import cafe.woden.ircclient.irc.backend.IrcBackendRuntimeClientService;
import cafe.woden.ircclient.model.TargetRef;
import io.reactivex.rxjava3.core.Completable;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Changing the settings of a server that is connected. */
class ConnectionCoordinatorSettingsChangeTest {
  private static final String SERVER = "libera";
  private static final TargetRef STATUS = new TargetRef(SERVER, "status");

  private final IrcBackendRuntimeClientService irc = mock(IrcBackendRuntimeClientService.class);
  private final UiPort ui = mock(UiPort.class);
  private ConnectionCoordinator coordinator;

  @BeforeEach
  void openServer() {
    ServerRegistry serverRegistry = mock(ServerRegistry.class);
    ServerCatalog serverCatalog = mock(ServerCatalog.class);
    when(serverRegistry.serverIds()).thenReturn(Set.of(SERVER));
    when(serverRegistry.servers()).thenReturn(List.of(settings().build()));
    when(serverCatalog.containsId(SERVER)).thenReturn(true);
    when(irc.connect(SERVER)).thenReturn(Completable.never());
    when(irc.disconnect(SERVER, null)).thenReturn(Completable.complete());
    coordinator =
        new ConnectionCoordinator(
            new IrcConnectionLifecyclePortAdapter(irc),
            irc,
            irc,
            ui,
            serverRegistry,
            serverCatalog,
            mock(ConnectionRuntimeConfigPort.class),
            new LogProperties(false, true, false, true, true, true, 0, 50_000, 250, null),
            mock(TrayNotificationsPort.class),
            null,
            BackendAvailabilityReasonFormatter.builtInsBackendMetadata());
  }

  static Stream<Arguments> changesThatReconnect() {
    return Stream.of(
        change("backend plugin-a → plugin-b", s -> s.backendId("plugin-b")),
        change("backend plugin-a → plugin-b", s -> s.backendId("plugin-b").host("other")),
        change("endpoint new.example.net:6697 (tls)", s -> s.host("new.example.net")),
        change("endpoint irc.example.net:7000 (tls)", s -> s.port(7000)),
        change("endpoint irc.example.net:6697 (plain)", s -> s.tls(false)),
        change("TLS certificate validation disabled", s -> s.trustAllCertificates(true)),
        change(
            "proxy updated",
            s -> s.proxy(new IrcProperties.Proxy(true, "proxy", 1080, "", "", true, 0, 0))),
        change("server password updated", s -> s.serverPassword("new")),
        change("authentication profile updated", s -> s.login("new")),
        change("authentication profile updated", s -> s.realName("New Name")),
        change(
            "authentication profile updated",
            s -> s.sasl(new IrcProperties.Server.Sasl(true, "user", "secret", "PLAIN", true))));
  }

  @ParameterizedTest
  @MethodSource("changesThatReconnect")
  void reconnectsAndSaysWhatChanged(String reason, UnaryOperator<ServerBuilder> change) {
    connect();

    update(change);

    verify(ui)
        .appendStatus(
            STATUS, "(servers)", "Connection settings changed (" + reason + "); reconnecting…");
    verify(irc).disconnect(SERVER, null);
    verify(irc).connect(SERVER);
  }

  @Test
  void saysWhenCertificatesAreCheckedAgain() {
    connect();
    update(s -> s.trustAllCertificates(true));

    update(s -> s);

    verify(ui)
        .appendStatus(
            STATUS,
            "(servers)",
            "Connection settings changed (TLS certificate validation enabled); reconnecting…");
  }

  static Stream<Arguments> changesThatDoNotReconnect() {
    return Stream.of(
        change("nothing", s -> s),
        change("nick", s -> s.nick("newnick")),
        change("auto-join", s -> s.autoJoin(List.of("#java"))),
        change("perform", s -> s.perform(List.of("/mode +i"))),
        change("spaces around the host", s -> s.host(" irc.example.net ")));
  }

  @ParameterizedTest
  @MethodSource("changesThatDoNotReconnect")
  void staysConnectedForOtherChanges(String what, UnaryOperator<ServerBuilder> change) {
    connect();

    update(change);

    verify(ui, never()).appendStatus(any(), eq("(servers)"), anyString());
    verify(irc, never()).connect(SERVER);
  }

  @Test
  void doesNotConnectAServerThatIsOffline() {
    update(s -> s.host("new.example.net"));

    verify(irc, never()).connect(SERVER);
  }

  @Test
  void connectsAgainAfterAFailedConnectionIsCorrected() {
    when(irc.connect(SERVER)).thenReturn(Completable.error(new IllegalStateException("refused")));
    coordinator.connectOne(SERVER);
    coordinator.handleConnectivityEvent(
        SERVER, new IrcEvent.Disconnected(Instant.now(), "refused"), null);
    when(irc.connect(SERVER)).thenReturn(Completable.never());

    update(s -> s.host("new.example.net"));

    verify(irc, times(2)).connect(SERVER);
  }

  private void connect() {
    coordinator.handleConnectivityEvent(
        SERVER, new IrcEvent.Connected(Instant.now(), "irc.example.net", 6697, "tester"), null);
    clearInvocations(ui);
  }

  private void update(UnaryOperator<ServerBuilder> change) {
    coordinator.onServersUpdated(List.of(change.apply(settings()).build()), null);
  }

  private static Arguments change(String name, UnaryOperator<ServerBuilder> change) {
    return Arguments.of(name, change);
  }

  private static ServerBuilder settings() {
    return IrcPropertiesTestFixtures.serverBuilder(SERVER)
        .host("irc.example.net")
        .port(6697)
        .tls(true)
        .backendId("plugin-a");
  }
}

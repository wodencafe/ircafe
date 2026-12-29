package cafe.woden.ircclient.ui.servertree.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.bouncer.api.BouncerAutoConnectStore;
import cafe.woden.ircclient.ui.servertree.ServerTreeBouncerBackends;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeBouncerAutoConnect;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeBouncerServers;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ServerTreeServerLabelPolicyTest {

  @Test
  void prettyServerLabelAppendsAutoForAutoConnectEphemeralServer() {
    BouncerAutoConnectStore autoConnectStore = mock(BouncerAutoConnectStore.class);
    when(autoConnectStore.backendId()).thenReturn(ServerTreeBouncerBackends.GENERIC);
    when(autoConnectStore.isEnabled("origin", "Pretty libera")).thenReturn(true);
    ServerTreeBouncerServers bouncerServers = new ServerTreeBouncerServers();
    bouncerServers.replaceOrigins(Map.of("bouncer:origin:libera", "origin"));

    ServerTreeServerLabelPolicy policy = new ServerTreeServerLabelPolicy();
    ServerTreeServerLabelPolicy.Context context =
        ServerTreeServerLabelPolicy.context(
            Map.of("bouncer:origin:libera", "Pretty libera"),
            Set.of("bouncer:origin:libera"),
            bouncerServers,
            new ServerTreeBouncerAutoConnect(List.of(autoConnectStore)));

    assertEquals(
        "Pretty libera (auto)", policy.prettyServerLabel(context, "bouncer:origin:libera"));
  }

  @Test
  void backendIdForEphemeralServerMatchesConfiguredBackendPrefix() {
    ServerTreeServerLabelPolicy policy = new ServerTreeServerLabelPolicy();
    ServerTreeServerLabelPolicy.Context context =
        ServerTreeServerLabelPolicy.context(
            Map.of(),
            Set.of("znc:origin:network"),
            new ServerTreeBouncerServers(),
            new ServerTreeBouncerAutoConnect(null));

    assertEquals(
        ServerTreeBouncerBackends.ZNC,
        policy.backendIdForEphemeralServer(context, "znc:origin:network"));
    assertNull(policy.backendIdForEphemeralServer(context, "libera"));
  }

  @Test
  void originForServerFallsBackToParsingCompoundServerId() {
    ServerTreeServerLabelPolicy policy = new ServerTreeServerLabelPolicy();
    ServerTreeServerLabelPolicy.Context context =
        ServerTreeServerLabelPolicy.context(
            Map.of(),
            Set.of("bouncer:origin:network"),
            new ServerTreeBouncerServers(),
            new ServerTreeBouncerAutoConnect(null));

    assertEquals(
        "origin",
        policy.originForServer(
            context, ServerTreeBouncerBackends.GENERIC, "bouncer:origin:network"));
  }
}

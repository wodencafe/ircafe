package cafe.woden.ircclient.ui.servertree.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

import cafe.woden.ircclient.app.api.ConnectionState;
import cafe.woden.ircclient.interceptors.api.InterceptorStorePort;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.servertree.ServerTreeDockable.ChannelSortMode;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeData;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.tree.DefaultMutableTreeNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ServerTreeRemovedServersTest {

  private static final TargetRef CATS = new TargetRef("libera", "#cats");
  private static final TargetRef DOGS = new TargetRef("oftc", "#dogs");

  private final ServerTreeRuntimeState runtimeState = new ServerTreeRuntimeState(16, __ -> {});
  private final ServerTreeChannelStateStore channels = new ServerTreeChannelStateStore();
  private final Map<TargetRef, DefaultMutableTreeNode> leaves = new HashMap<>();
  private final Set<DefaultMutableTreeNode> typing = new HashSet<>();
  private final List<String> cleared = new ArrayList<>();

  @BeforeEach
  void addServers() {
    DefaultMutableTreeNode root = new DefaultMutableTreeNode("IRC");
    for (TargetRef channel : List.of(CATS, DOGS)) {
      DefaultMutableTreeNode node =
          new DefaultMutableTreeNode(new ServerTreeNodeData(channel, channel.target()));
      root.add(node);
      leaves.put(channel, node);
      typing.add(node);
      channels.channelSortModeByServer().put(channel.serverId(), ChannelSortMode.CUSTOM);
      runtimeState.setServerConnectionState(channel.serverId(), ConnectionState.CONNECTED);
    }
  }

  @Test
  void forgetsOnlyTheRemovedServer() {
    removedServers(null).forget(" libera ");

    assertOnlyOftcIsLeft();
  }

  @Test
  void forgetsTheServerEvenIfItsHitsCannotBeCleared() {
    InterceptorStorePort interceptors = mock(InterceptorStorePort.class);
    doThrow(new IllegalStateException("closed")).when(interceptors).clearServerHits("libera");

    removedServers(interceptors).forget("libera");

    assertOnlyOftcIsLeft();
  }

  private void assertOnlyOftcIsLeft() {
    assertEquals(ConnectionState.DISCONNECTED, runtimeState.connectionStateForServer("libera"));
    assertEquals(ConnectionState.CONNECTED, runtimeState.connectionStateForServer("oftc"));
    assertEquals(Set.of("oftc"), channels.channelSortModeByServer().keySet());
    assertEquals(Set.of(DOGS), leaves.keySet());
    assertEquals(Set.of(leaves.get(DOGS)), typing);
    assertEquals(List.of("hovered libera", "online libera"), cleared);
  }

  private ServerTreeRemovedServers removedServers(InterceptorStorePort interceptors) {
    return new ServerTreeRemovedServers(
        new ServerTreeServerStateCleaner(),
        interceptors,
        runtimeState,
        channels,
        leaves,
        typing,
        serverId -> cleared.add("hovered " + serverId),
        serverId -> cleared.add("online " + serverId));
  }
}

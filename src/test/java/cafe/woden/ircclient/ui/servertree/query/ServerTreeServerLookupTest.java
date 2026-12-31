package cafe.woden.ircclient.ui.servertree.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.servertree.model.ServerNodes;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.tree.DefaultMutableTreeNode;
import org.junit.jupiter.api.Test;

class ServerTreeServerLookupTest {

  private final DefaultMutableTreeNode root = new DefaultMutableTreeNode("root");
  private final Map<String, ServerNodes> servers = new LinkedHashMap<>();
  private final Map<TargetRef, DefaultMutableTreeNode> leaves = new LinkedHashMap<>();
  private final ServerTreeServerLookup lookup =
      new ServerTreeServerLookup(new ServerTreeServerNodeResolver(), servers, leaves, root);

  @Test
  void findsTheNodesOfOneServer() {
    ServerNodes libera = addServer("libera");
    addServer("oftc");
    DefaultMutableTreeNode channelList = new DefaultMutableTreeNode("Channel List");
    leaves.put(TargetRef.channelList("libera"), channelList);

    assertTrue(lookup.hasServer(" libera "));
    assertSame(libera, lookup.nodes(" libera "));
    assertSame(libera.serverNode, lookup.serverNode("libera"));
    assertSame(libera.pmNode, lookup.privateMessagesNode("libera"));
    assertSame(channelList, lookup.channelListNode("libera"));
    assertSame(libera.monitorNode, lookup.monitorNode("libera"));
    assertSame(libera.interceptorsNode, lookup.interceptorsNode("libera"));
  }

  @Test
  void findsNothingForAnUnknownServer() {
    addServer("libera");

    assertFalse(lookup.hasServer("oftc"));
    assertNull(lookup.nodes(null));
    assertNull(lookup.serverNode("oftc"));
    assertNull(lookup.privateMessagesNode("oftc"));
    assertNull(lookup.channelListNode("oftc"));
    assertNull(lookup.monitorNode("oftc"));
    assertNull(lookup.interceptorsNode("oftc"));
    assertFalse(lookup.isMonitorGroupShown("oftc"));
    assertFalse(lookup.isInterceptorsGroupShown("oftc"));
  }

  @Test
  void tellsWhichGroupIsShown() {
    ServerNodes libera = addServer("libera");
    libera.otherNode.add(libera.monitorNode);
    assertTrue(lookup.isMonitorGroupShown("libera"));
    assertFalse(lookup.isInterceptorsGroupShown("libera"));

    libera.monitorNode.removeFromParent();
    libera.serverNode.add(libera.interceptorsNode);
    assertFalse(lookup.isMonitorGroupShown("libera"));
    assertTrue(lookup.isInterceptorsGroupShown("libera"));
  }

  @Test
  void prefersTheServerOfTheRememberedSelection() {
    assertEquals("", lookup.firstServerId(() -> null));
    assertNull(lookup.firstServerStatusRef());

    addServer("libera");
    addServer("oftc");
    assertEquals("libera", lookup.firstServerId(() -> null));
    assertEquals("oftc", lookup.firstServerId(() -> new TargetRef("oftc", "#cat")));
    assertEquals("libera", lookup.firstServerId(() -> new TargetRef("gone", "#cat")));
    assertEquals(new TargetRef("libera", "status"), lookup.firstServerStatusRef());
  }

  @Test
  void skipsHiddenServersWhenChoosingTheFirst() {
    addServer("hidden").serverNode.removeFromParent();
    assertEquals("", lookup.firstServerId(() -> new TargetRef("hidden", "#cat")));
    assertNull(lookup.firstServerStatusRef());

    addServer("libera");
    assertEquals("libera", lookup.firstServerId(() -> new TargetRef("hidden", "#cat")));
    assertEquals(new TargetRef("libera", "status"), lookup.firstServerStatusRef());
    assertTrue(lookup.hasServer("hidden"));
  }

  private ServerNodes addServer(String id) {
    ServerNodes nodes =
        new ServerNodes(
            new DefaultMutableTreeNode(id),
            new DefaultMutableTreeNode("Private messages"),
            new DefaultMutableTreeNode("Other"),
            new DefaultMutableTreeNode("Monitor"),
            new DefaultMutableTreeNode("Interceptors"),
            new TargetRef(id, "status"),
            TargetRef.notifications(id),
            TargetRef.logViewer(id),
            TargetRef.channelList(id),
            TargetRef.weechatFilters(id),
            TargetRef.ignores(id),
            TargetRef.dccTransfers(id));
    servers.put(id, nodes);
    root.add(nodes.serverNode);
    return nodes;
  }
}

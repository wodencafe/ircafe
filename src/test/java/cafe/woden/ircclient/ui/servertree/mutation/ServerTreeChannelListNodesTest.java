package cafe.woden.ircclient.ui.servertree.mutation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.servertree.model.ServerNodes;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeData;
import java.util.HashMap;
import java.util.Map;
import javax.swing.JTree;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import org.junit.jupiter.api.Test;

class ServerTreeChannelListNodesTest {

  private static final TargetRef CHANNEL_LIST = TargetRef.channelList("libera");

  @Test
  void addsAMissingNodeOnceAndShowsIt() {
    DefaultMutableTreeNode serverNode = new DefaultMutableTreeNode("libera");
    serverNode.add(new DefaultMutableTreeNode("Status"));
    DefaultTreeModel model = new DefaultTreeModel(serverNode);
    JTree tree = new JTree(model);
    assertEquals(2, tree.getRowCount());
    Map<TargetRef, DefaultMutableTreeNode> leaves = new HashMap<>();
    ServerTreeChannelListNodes nodes =
        new ServerTreeChannelListNodes(
            new ServerTreeChannelListNodeEnsurer(), "Channels", leaves, model);
    ServerNodes server =
        new ServerNodes(
            serverNode, null, null, null, null, null, null, null, CHANNEL_LIST, null, null, null);

    DefaultMutableTreeNode added = nodes.getOrAdd(server);

    assertSame(added, nodes.getOrAdd(server));
    assertSame(added, leaves.get(CHANNEL_LIST));
    assertEquals("Channels", ((ServerTreeNodeData) added.getUserObject()).label);
    assertEquals(3, tree.getRowCount());
    assertSame(added, tree.getPathForRow(1).getLastPathComponent());
  }
}

package cafe.woden.ircclient.ui.servertree.coordinator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeClassifier;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeData;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeKinds;
import cafe.woden.ircclient.ui.servertree.policy.ServerTreeSelectionPersistencePolicy;
import cafe.woden.ircclient.ui.servertree.query.ServerTreeNodeAccess;
import java.util.Map;
import javax.swing.JTree;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import org.junit.jupiter.api.Test;

class ServerTreeLastSelectionTest {

  private static final TargetRef CHANNEL = new TargetRef("libera", "#java");
  private static final TargetRef NETWORK_CHANNELS = TargetRef.channelList("libera", "oftc");

  private final DefaultMutableTreeNode root = new DefaultMutableTreeNode("root");
  private final DefaultMutableTreeNode server = add(root, "libera");
  private final DefaultMutableTreeNode channel =
      add(server, new ServerTreeNodeData(CHANNEL, "#java"));
  private final DefaultMutableTreeNode monitor =
      add(server, new ServerTreeNodeData(null, "Monitor"));
  private final DefaultMutableTreeNode interceptors =
      add(server, new ServerTreeNodeData(null, "Interceptors"));
  private final DefaultMutableTreeNode network = add(server, "oftc");

  private final JTree tree = new JTree(root);
  private final ServerTreeSelectionBroadcastCoordinator broadcasts =
      new ServerTreeSelectionBroadcastCoordinator();
  private final ServerTreeLastSelection lastSelection =
      new ServerTreeLastSelection(
          new ServerTreeSelectionPersistencePolicy(),
          broadcasts,
          tree,
          new ServerTreeNodeAccess(
              tree, root, root, new DefaultMutableTreeNode(), node -> node == server),
          new ServerTreeNodeKinds(
              new ServerTreeNodeClassifier(),
              "Private messages",
              "Interceptors",
              "Monitor",
              "Other",
              node -> node == server),
          Map.of(network, NETWORK_CHANNELS)::get);

  @Test
  void remembersTheTargetOfTheSelectedNode() {
    assertNull(lastSelection.targetToRemember());

    assertEquals(CHANNEL, rememberedAfterSelecting(channel));
    assertEquals(TargetRef.monitorGroup("libera"), rememberedAfterSelecting(monitor));
    assertEquals(TargetRef.interceptorsGroup("libera"), rememberedAfterSelecting(interceptors));
    assertEquals(NETWORK_CHANNELS, rememberedAfterSelecting(network));
    assertNull(rememberedAfterSelecting(server));
  }

  @Test
  void prefersTheTargetOpenedLast() {
    broadcasts.publishSelection(CHANNEL);

    assertEquals(CHANNEL, rememberedAfterSelecting(monitor));
  }

  private TargetRef rememberedAfterSelecting(DefaultMutableTreeNode node) {
    tree.setSelectionPath(new TreePath(node.getPath()));
    return lastSelection.targetToRemember();
  }

  private static DefaultMutableTreeNode add(DefaultMutableTreeNode parent, Object userObject) {
    DefaultMutableTreeNode node = new DefaultMutableTreeNode(userObject);
    parent.add(node);
    return node;
  }
}

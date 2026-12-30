package cafe.woden.ircclient.ui.servertree.coordinator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeData;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeBouncerServers;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import javax.swing.tree.DefaultMutableTreeNode;
import org.junit.jupiter.api.Test;

class ServerTreeStatusLabelManagerTest {

  private final ServerTreeStatusLabelManager manager = new ServerTreeStatusLabelManager();

  @Test
  void statusLeafLabelReflectsBouncerControlMembership() {
    ServerTreeBouncerServers bouncerServers = new ServerTreeBouncerServers();
    bouncerServers.replaceControlServers(Set.of("work"));

    ServerTreeStatusLabelManager.Context context =
        ServerTreeStatusLabelManager.context(
            "Server", "Bouncer Control", bouncerServers, new HashMap<>(), __ -> {});

    assertEquals("Server", manager.statusLeafLabelForServer(context, "libera"));
    assertEquals("Bouncer Control", manager.statusLeafLabelForServer(context, "work"));
  }

  @Test
  void updateBouncerControlLabelsRewritesAffectedStatusNodes() {
    TargetRef statusRef = new TargetRef("libera", "status");
    DefaultMutableTreeNode statusNode =
        new DefaultMutableTreeNode(new ServerTreeNodeData(statusRef, "Server"));
    Map<TargetRef, DefaultMutableTreeNode> leaves = new HashMap<>();
    leaves.put(statusRef, statusNode);

    DefaultMutableTreeNode[] changed = new DefaultMutableTreeNode[1];
    ServerTreeStatusLabelManager.Context context =
        ServerTreeStatusLabelManager.context(
            "Server",
            "Bouncer Control",
            new ServerTreeBouncerServers(),
            leaves,
            node -> changed[0] = node);

    manager.updateBouncerControlLabels(context, Set.of("libera"));

    assertSame(statusNode, changed[0]);
    Object userObject = statusNode.getUserObject();
    assertEquals("Bouncer Control", ((ServerTreeNodeData) userObject).label);
  }
}

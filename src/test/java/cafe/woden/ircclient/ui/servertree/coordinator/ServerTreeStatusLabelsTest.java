package cafe.woden.ircclient.ui.servertree.coordinator;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeData;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeBouncerServers;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.tree.DefaultMutableTreeNode;
import org.junit.jupiter.api.Test;

class ServerTreeStatusLabelsTest {

  private final Map<TargetRef, DefaultMutableTreeNode> leaves = new HashMap<>();
  private final List<DefaultMutableTreeNode> changed = new ArrayList<>();
  private final ServerTreeStatusLabels labels =
      new ServerTreeStatusLabels(
          new ServerTreeStatusLabelManager(),
          "Server",
          "Bouncer Control",
          new ServerTreeBouncerServers(),
          leaves,
          changed::add);

  @Test
  void renamesOnlyTheStatusNodesOfServersThatChange() {
    DefaultMutableTreeNode work = addStatusNode("work");
    DefaultMutableTreeNode libera = addStatusNode("libera");
    assertEquals("Server", labels.label("work"));

    labels.replaceControlServers(Set.of("work", "missing"));
    assertEquals("Bouncer Control", labels.label("work"));
    assertEquals("Bouncer Control", nameOf(work));
    assertEquals("Server", labels.label("libera"));
    assertEquals("Server", nameOf(libera));
    assertEquals(List.of(work), changed);

    labels.replaceControlServers(Set.of("work"));
    assertEquals(List.of(work), changed);

    labels.replaceControlServers(Set.of());
    assertEquals("Server", labels.label("work"));
    assertEquals("Server", nameOf(work));
    assertEquals(List.of(work, work), changed);
  }

  private DefaultMutableTreeNode addStatusNode(String serverId) {
    TargetRef ref = new TargetRef(serverId, "status");
    DefaultMutableTreeNode node =
        new DefaultMutableTreeNode(new ServerTreeNodeData(ref, labels.label(serverId)));
    leaves.put(ref, node);
    return node;
  }

  private static String nameOf(DefaultMutableTreeNode node) {
    return ((ServerTreeNodeData) node.getUserObject()).label;
  }
}

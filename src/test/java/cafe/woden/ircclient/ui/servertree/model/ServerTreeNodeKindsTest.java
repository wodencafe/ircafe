package cafe.woden.ircclient.ui.servertree.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cafe.woden.ircclient.model.TargetRef;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;
import javax.swing.tree.DefaultMutableTreeNode;
import org.junit.jupiter.api.Test;

class ServerTreeNodeKindsTest {

  private final DefaultMutableTreeNode server = new DefaultMutableTreeNode("libera");
  private final DefaultMutableTreeNode privateMessages = new DefaultMutableTreeNode("PMs");
  private final DefaultMutableTreeNode interceptors =
      node(TargetRef.interceptorsGroup("libera"), "Catchers");
  private final DefaultMutableTreeNode monitor = node(TargetRef.monitorGroup("libera"), "Watch");
  private final DefaultMutableTreeNode other = new DefaultMutableTreeNode("More");
  private final DefaultMutableTreeNode channel = node(new TargetRef("libera", "#cat"), "Watch");
  private final DefaultMutableTreeNode elsewhere = new DefaultMutableTreeNode("Elsewhere");

  private final ServerTreeNodeKinds kinds =
      new ServerTreeNodeKinds(
          new ServerTreeNodeClassifier(), "PMs", "Catchers", "Watch", "More", server::equals);

  ServerTreeNodeKindsTest() {
    Stream.of(privateMessages, other, channel).forEach(server::add);
    Stream.of(interceptors, monitor).forEach(other::add);
  }

  @Test
  void recognizesEachGroupByItsOwnLabel() {
    assertEquals(List.of(privateMessages), matching(kinds::isPrivateMessagesGroup));
    assertEquals(List.of(interceptors), matching(kinds::isInterceptorsGroup));
    assertEquals(List.of(monitor), matching(kinds::isMonitorGroup));
    assertEquals(List.of(other), matching(kinds::isOtherGroup));
  }

  @Test
  void findsTheOwningServer() {
    assertEquals("libera", kinds.owningServerId(server));
    assertEquals("libera", kinds.owningServerId(monitor));
    assertEquals("libera", kinds.owningServerId(channel));
    assertEquals("", kinds.owningServerId(elsewhere));
    assertEquals("", kinds.owningServerId(null));
  }

  private List<DefaultMutableTreeNode> matching(Predicate<DefaultMutableTreeNode> kind) {
    return Stream.of(server, privateMessages, interceptors, monitor, other, channel, elsewhere)
        .filter(kind)
        .toList();
  }

  private static DefaultMutableTreeNode node(TargetRef ref, String label) {
    return new DefaultMutableTreeNode(new ServerTreeNodeData(ref, label));
  }
}

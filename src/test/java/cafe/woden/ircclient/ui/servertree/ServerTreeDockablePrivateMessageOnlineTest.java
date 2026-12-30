package cafe.woden.ircclient.ui.servertree;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cafe.woden.ircclient.app.api.ConnectionState;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.controls.ConnectButton;
import cafe.woden.ircclient.ui.controls.DisconnectButton;
import cafe.woden.ircclient.ui.icons.SvgIcons;
import cafe.woden.ircclient.ui.icons.SvgIcons.Palette;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeData;
import java.awt.Component;
import java.awt.Container;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.event.TreeModelEvent;
import javax.swing.event.TreeModelListener;
import javax.swing.tree.DefaultMutableTreeNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Checks the online icon of private messages in a real tree. */
class ServerTreeDockablePrivateMessageOnlineTest {

  private static final TargetRef ALICE = new TargetRef("libera", "alice");
  private static final TargetRef BOB = new TargetRef("libera", "bob");
  private static final TargetRef CAROL = new TargetRef("oftc", "carol");

  private final List<Object> refreshed = new ArrayList<>();
  private ServerTreeDockable dockable;

  @BeforeEach
  void openTree() throws Exception {
    run(() -> {
      dockable =
          ServerTreeDockableTestSupport.newDockable(
              null,
              null,
              null,
              null,
              null,
              new ConnectButton(),
              new DisconnectButton(),
              null,
              null,
              null,
              null);
      dockable.ensureNode(ALICE);
      dockable.ensureNode(BOB);
      dockable.ensureNode(CAROL);
      tree(dockable).getModel().addTreeModelListener(new RefreshRecorder());
    });
  }

  @AfterEach
  void closeTree() throws Exception {
    run(() -> dockable.shutdown());
  }

  @Test
  void showsWhoIsOnline() throws Exception {
    assertOnline();

    run(() -> dockable.setPrivateMessageOnlineState(" libera ", " alice ", true));
    assertOnline(ALICE);
    assertEquals(List.of(ALICE), refreshed);

    run(() -> dockable.setPrivateMessageOnlineState("libera", "alice", false));
    assertOnline();
    assertEquals(List.of(ALICE, ALICE), refreshed);
  }

  @Test
  void remembersWhoIsOnlineBeforeTheirPrivateMessageOpens() throws Exception {
    TargetRef dave = new TargetRef("libera", "dave");

    run(() -> dockable.setPrivateMessageOnlineState("libera", "dave", true));
    assertEquals(List.of(), refreshed);

    run(() -> dockable.ensureNode(dave));
    assertEquals("online", icon(dave));
  }

  @Test
  void remembersWhoIsOnlineWhileTheirPrivateMessageIsClosed() throws Exception {
    everyoneIsOnline();

    run(() -> {
      dockable.removeTarget(ALICE);
      dockable.removeTarget(BOB);
      dockable.setPrivateMessageOnlineState("libera", "bob", false);
      dockable.ensureNode(ALICE);
      dockable.ensureNode(BOB);
    });

    assertOnline(ALICE, CAROL);
  }

  @Test
  void forgetsClosedPrivateMessagesWhenTheServerDisconnects() throws Exception {
    run(() -> dockable.setServerConnectionState("libera", ConnectionState.CONNECTED));
    everyoneIsOnline();

    run(() -> {
      dockable.removeTarget(ALICE);
      dockable.setServerConnectionState("libera", ConnectionState.DISCONNECTED);
      dockable.ensureNode(ALICE);
    });

    assertOnline(CAROL);
  }

  @Test
  void clearsOnlyTheGivenServer() throws Exception {
    everyoneIsOnline();

    run(() -> dockable.clearPrivateMessageOnlineStates("libera"));

    assertOnline(CAROL);
  }

  @Test
  void clearsTheServerThatDisconnects() throws Exception {
    run(() -> dockable.setServerConnectionState("libera", ConnectionState.CONNECTED));
    everyoneIsOnline();
    assertOnline(ALICE, BOB, CAROL);

    run(() -> dockable.setServerConnectionState("libera", ConnectionState.DISCONNECTED));

    assertOnline(CAROL);
  }

  @Test
  void ignoresChannelsAndMissingNames() throws Exception {
    run(() -> {
      dockable.ensureNode(new TargetRef("libera", "#ircafe"));
      dockable.setPrivateMessageOnlineState("libera", "#ircafe", true);
      dockable.setPrivateMessageOnlineState("", "alice", true);
      dockable.setPrivateMessageOnlineState("libera", null, true);
      dockable.clearPrivateMessageOnlineStates(null);
    });

    assertOnline();
    assertEquals(List.of(), refreshed);
  }

  private void everyoneIsOnline() throws Exception {
    run(() -> {
      for (TargetRef ref : List.of(ALICE, BOB, CAROL)) {
        dockable.setPrivateMessageOnlineState(ref.serverId(), ref.target(), true);
      }
    });
  }

  private void assertOnline(TargetRef... expected) throws Exception {
    List<TargetRef> online = new ArrayList<>();
    for (TargetRef ref : List.of(ALICE, BOB, CAROL)) {
      if (icon(ref).equals("online")) online.add(ref);
    }
    assertEquals(List.of(expected), online);
  }

  private String icon(TargetRef ref) throws Exception {
    return onEdt(() -> {
      JTree tree = tree(dockable);
      JLabel label =
          (JLabel)
              tree.getCellRenderer()
                  .getTreeCellRendererComponent(tree, node(ref), false, false, true, 0, false);
      int size = label.getIcon().getIconWidth();
      int[] shown = pixels(label.getIcon());
      if (Arrays.equals(shown, pixels(SvgIcons.icon("pm-online", size, Palette.TREE_PM_ONLINE)))) {
        return "online";
      }
      if (Arrays.equals(
          shown, pixels(SvgIcons.icon("pm-offline", size, Palette.TREE_PM_OFFLINE)))) {
        return "offline";
      }
      throw new AssertionError("unexpected icon for " + ref);
    });
  }

  private static int[] pixels(Icon icon) {
    BufferedImage image =
        new BufferedImage(icon.getIconWidth(), icon.getIconHeight(), BufferedImage.TYPE_INT_ARGB);
    var graphics = image.createGraphics();
    icon.paintIcon(new JLabel(), graphics, 0, 0);
    graphics.dispose();
    return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
  }

  private DefaultMutableTreeNode node(TargetRef ref) {
    DefaultMutableTreeNode root = (DefaultMutableTreeNode) tree(dockable).getModel().getRoot();
    return Collections.list(root.depthFirstEnumeration()).stream()
        .map(DefaultMutableTreeNode.class::cast)
        .filter(node -> ref.equals(refOf(node)))
        .findFirst()
        .orElseThrow();
  }

  private static TargetRef refOf(Object node) {
    return node instanceof DefaultMutableTreeNode treeNode
            && treeNode.getUserObject() instanceof ServerTreeNodeData data
        ? data.ref
        : null;
  }

  private static JTree tree(Container parent) {
    for (Component child : parent.getComponents()) {
      if (child instanceof JTree tree) return tree;
      if (child instanceof Container container) {
        JTree tree = tree(container);
        if (tree != null) return tree;
      }
    }
    return null;
  }

  private static void run(Runnable action) throws Exception {
    onEdt(() -> {
      action.run();
      return null;
    });
  }

  private static <T> T onEdt(Callable<T> action) throws Exception {
    FutureTask<T> task = new FutureTask<>(action);
    SwingUtilities.invokeLater(task);
    return task.get();
  }

  private final class RefreshRecorder implements TreeModelListener {
    @Override
    public void treeNodesChanged(TreeModelEvent event) {
      if (event.getChildren() == null) return;
      for (Object child : event.getChildren()) {
        if (refOf(child) != null) refreshed.add(refOf(child));
      }
    }

    @Override
    public void treeNodesInserted(TreeModelEvent event) {}

    @Override
    public void treeNodesRemoved(TreeModelEvent event) {}

    @Override
    public void treeStructureChanged(TreeModelEvent event) {}
  }
}

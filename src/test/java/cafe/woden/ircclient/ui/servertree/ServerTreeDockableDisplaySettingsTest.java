package cafe.woden.ircclient.ui.servertree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.controls.ConnectButton;
import cafe.woden.ircclient.ui.controls.DisconnectButton;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeData;
import cafe.woden.ircclient.ui.settings.UiSettingsBus;
import cafe.woden.ircclient.ui.settings.UiSettingsTestFixtures;
import cafe.woden.ircclient.ui.util.UiFontKeys;
import io.reactivex.rxjava3.disposables.Disposable;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Changes settings while the server tree shows an active channel. */
class ServerTreeDockableDisplaySettingsTest {

  private static final TargetRef CHANNEL = new TargetRef("libera", "#ircafe");

  private final UiSettingsBus bus =
      UiSettingsTestFixtures.bus(
          UiSettingsTestFixtures.builder().serverTreeUnreadChannelColor("#112233").build());
  private ServerTreeDockable dockable;

  @BeforeEach
  void openTree() throws Exception {
    onEdt(() -> {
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
              bus,
              null);
      dockable.ensureNode(CHANNEL);
      dockable.markUnread(CHANNEL);
      return null;
    });
  }

  @AfterEach
  void closeTree() throws Exception {
    onEdt(() -> {
      dockable.shutdown();
      return null;
    });
  }

  @Test
  void usesTheChosenChannelColors() throws Exception {
    assertEquals(new Color(0x112233), onEdt(() -> channel().getForeground()));

    change(UiSettingsTestFixtures.builder().serverTreeUnreadChannelColor("#445566"));
    assertEquals(new Color(0x445566), onEdt(() -> channel().getForeground()));

    change(UiSettingsTestFixtures.builder().serverTreeHighlightChannelColor("#778899"));
    assertNotEquals(new Color(0x778899), onEdt(() -> channel().getForeground()));
    onEdt(() -> {
      dockable.markHighlight(CHANNEL);
      return null;
    });
    assertEquals(new Color(0x778899), onEdt(() -> channel().getForeground()));
  }

  @Test
  void hidesAndShowsBadges() throws Exception {
    int withBadges = onEdt(() -> channel().getPreferredSize().width);

    change(UiSettingsTestFixtures.builder().serverTreeNotificationBadgesEnabled(false));
    int withoutBadges = onEdt(() -> channel().getPreferredSize().width);
    assertTrue(withoutBadges < withBadges, withoutBadges + " < " + withBadges);

    change(UiSettingsTestFixtures.builder());
    assertEquals(withBadges, onEdt(() -> channel().getPreferredSize().width));
  }

  @Test
  void resizesBadgesWhenOnlyTheirSizeChanges() throws Exception {
    int normal = onEdt(() -> channel().getPreferredSize().width);

    onEdt(() -> {
      bus.setServerTreeBadgeScalePercent(150);
      return null;
    });

    int larger = onEdt(() -> channel().getPreferredSize().width);
    assertTrue(larger > normal, larger + " > " + normal);
  }

  @Test
  void stopsShowingTypingWhenItIsTurnedOff() throws Exception {
    onEdt(() -> {
      dockable.markTypingActivity(CHANNEL, "active");
      return null;
    });
    assertTrue(onEdt(this::typing));

    change(UiSettingsTestFixtures.builder().typingIndicatorsTreeEnabled(false));
    assertEquals(false, onEdt(this::typing));

    onEdt(() -> {
      dockable.markTypingActivity(CHANNEL, "active");
      return null;
    });
    assertEquals(false, onEdt(this::typing));
  }

  @Test
  void keepsTheSelectionWithoutAnnouncingItAgain() throws Exception {
    List<TargetRef> announced = new CopyOnWriteArrayList<>();
    onEdt(() -> {
      dockable.selectTarget(CHANNEL);
      return null;
    });
    onEdt(() -> null);
    Disposable subscription = dockable.selectionStream().subscribe(announced::add);
    try {
      change(UiSettingsTestFixtures.builder().serverTreeUnreadChannelColor("#445566"));
      onEdt(() -> null);
      assertEquals(CHANNEL, onEdt(this::selected));

      onEdt(() -> {
        bus.setServerTreeBadgeScalePercent(150);
        return null;
      });
      onEdt(() -> null);
      onEdt(() -> null);
      assertEquals(CHANNEL, onEdt(this::selected));
      assertEquals(List.of(CHANNEL), announced);
    } finally {
      subscription.dispose();
    }
  }

  @Test
  void usesANewFontAndKeepsGroupsAsTheyWere() throws Exception {
    Font before = UIManager.getFont(UiFontKeys.TREE_FONT);
    Font larger = new Font(Font.DIALOG, Font.BOLD, 31);
    TreePath collapsed =
        onEdt(() -> {
          dockable.ensureNode(new TargetRef("oftc", "#debian"));
          dockable.selectTarget(CHANNEL);
          TreePath group = new TreePath(node(new TargetRef("oftc", "#debian")).getPath());
          tree(dockable).collapsePath(group.getParentPath());
          return group.getParentPath();
        });
    try {
      onEdt(() -> UIManager.put(UiFontKeys.TREE_FONT, larger));
      change(UiSettingsTestFixtures.builder());

      assertEquals(larger, onEdt(() -> tree(dockable).getFont()));
      assertTrue(onEdt(() -> tree(dockable).getRowBounds(0).height) >= 31);
      assertTrue(onEdt(() -> tree(dockable).isVisible(new TreePath(node().getPath()))));
      assertTrue(onEdt(() -> tree(dockable).isCollapsed(collapsed)));
      assertEquals(CHANNEL, onEdt(this::selected));
    } finally {
      onEdt(() -> UIManager.put(UiFontKeys.TREE_FONT, before));
    }
  }

  private void change(UiSettingsTestFixtures.Builder settings) throws Exception {
    onEdt(() -> {
      bus.set(settings.build());
      return null;
    });
    onEdt(() -> null);
  }

  private TargetRef selected() {
    return tree(dockable).getLastSelectedPathComponent() instanceof DefaultMutableTreeNode node
            && node.getUserObject() instanceof ServerTreeNodeData data
        ? data.ref
        : null;
  }

  private boolean typing() {
    return ((ServerTreeNodeData) node().getUserObject()).hasTypingActivity();
  }

  private Component channel() {
    JTree tree = tree(dockable);
    return tree.getCellRenderer()
        .getTreeCellRendererComponent(tree, node(), false, false, true, 0, false);
  }

  private DefaultMutableTreeNode node() {
    return node(CHANNEL);
  }

  private DefaultMutableTreeNode node(TargetRef ref) {
    DefaultMutableTreeNode root = (DefaultMutableTreeNode) tree(dockable).getModel().getRoot();
    return Collections.list(root.depthFirstEnumeration()).stream()
        .map(DefaultMutableTreeNode.class::cast)
        .filter(
            node -> node.getUserObject() instanceof ServerTreeNodeData data && ref.equals(data.ref))
        .findFirst()
        .orElseThrow();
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

  private static <T> T onEdt(Callable<T> action) throws Exception {
    FutureTask<T> task = new FutureTask<>(action);
    SwingUtilities.invokeLater(task);
    return task.get();
  }
}

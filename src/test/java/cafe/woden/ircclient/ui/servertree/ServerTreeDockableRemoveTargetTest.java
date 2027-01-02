package cafe.woden.ircclient.ui.servertree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import cafe.woden.ircclient.config.RuntimeConfigStoreTestFixtures;
import cafe.woden.ircclient.config.adapter.RuntimeConfigServerTreeAdapter;
import cafe.woden.ircclient.config.api.ServerTreeRuntimeConfigPort;
import cafe.woden.ircclient.config.properties.LogProperties;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.controls.ConnectButton;
import cafe.woden.ircclient.ui.controls.DisconnectButton;
import cafe.woden.ircclient.ui.servertree.ServerTreeDockable.ManagedChannelEntry;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeData;
import io.reactivex.rxjava3.disposables.Disposable;
import java.awt.Component;
import java.awt.Container;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Removes chats from a real tree and checks what is forgotten with them. */
class ServerTreeDockableRemoveTargetTest {

  private static final TargetRef JAVA = new TargetRef("libera", "#java");
  private static final TargetRef KOTLIN = new TargetRef("libera", "#kotlin");
  private static final TargetRef ALICE = new TargetRef("libera", "alice");
  private static final TargetRef BOB = new TargetRef("libera", "bob");

  @TempDir Path tempDir;
  private final List<String> changed = new CopyOnWriteArrayList<>();
  private ServerTreeRuntimeConfigPort config;
  private ServerTreeDockable dockable;
  private Disposable subscription;

  @BeforeEach
  void openTree() throws Exception {
    config =
        spy(
            new RuntimeConfigServerTreeAdapter(
                RuntimeConfigStoreTestFixtures.store(tempDir.resolve("ircafe.yml"))));
    open(true);
  }

  @AfterEach
  void closeTree() throws Exception {
    subscription.dispose();
    run(() -> dockable.shutdown());
  }

  @Test
  void forgetsTheSettingsOfARemovedChannel() throws Exception {
    run(() -> {
      dockable.setChannelPinned(JAVA, true);
      dockable.setChannelMuted(JAVA, true);
      dockable.setChannelAutoReattach(JAVA, false);
      dockable.setChannelMuted(KOTLIN, true);
    });
    config.rememberJoinedChannel("libera", "#java");
    changed.clear();

    run(() -> dockable.removeTarget(JAVA));

    assertEquals(List.of(KOTLIN, ALICE, BOB), chats());
    assertEquals(List.of("libera"), changed);
    assertFalse(config.readJoinedChannels("libera").contains("#java"));
    assertFalse(dockable.isChannelPinned(JAVA));
    assertFalse(dockable.isChannelMuted(JAVA));
    assertTrue(dockable.isChannelAutoReattach(JAVA));
    assertTrue(dockable.isChannelMuted(KOTLIN));

    // Opened again, it is a new channel at the end of the list.
    run(() -> dockable.ensureNode(JAVA));
    assertEquals(
        List.of("#kotlin", "#java"),
        dockable.managedChannelsForServer("libera").stream()
            .map(ManagedChannelEntry::channel)
            .toList());
    assertFalse(dockable.isChannelPinned(JAVA));
    assertFalse(dockable.isChannelMuted(JAVA));
    assertTrue(dockable.isChannelAutoReattach(JAVA));
  }

  @Test
  void forgetsARemovedPrivateChat() throws Exception {
    run(() -> dockable.removeTarget(ALICE));

    assertEquals(List.of(JAVA, KOTLIN, BOB), chats());
    verify(config).forgetPrivateMessageTarget("libera", "alice");
    assertEquals(List.of(), changed);
  }

  @Test
  void leavesSavedPrivateChatsAloneWhenTheyAreNotRemembered() throws Exception {
    closeTree();
    open(false);

    run(() -> dockable.removeTarget(ALICE));

    assertEquals(List.of(JAVA, KOTLIN, BOB), chats());
    verify(config, never()).forgetPrivateMessageTarget(any(), any());
  }

  @Test
  void keepsTheRestOfTheTreeAsItWas() throws Exception {
    run(() -> {
      dockable.selectTarget(KOTLIN);
      tree(dockable).collapsePath(path(ALICE).getParentPath());
    });

    run(() -> {
      dockable.removeTarget(JAVA);
      dockable.removeTarget(BOB);
    });

    assertEquals(List.of(KOTLIN, ALICE), chats());
    run(() -> {
      assertEquals(path(KOTLIN), tree(dockable).getSelectionPath());
      assertTrue(tree(dockable).isVisible(path(KOTLIN)));
      assertTrue(tree(dockable).isCollapsed(path(ALICE).getParentPath()));
    });
  }

  @Test
  void keepsBuiltInNodesAndIgnoresUnknownChats() throws Exception {
    List<TargetRef> before = onEdt(this::targets);

    run(() -> {
      dockable.removeTarget(null);
      dockable.removeTarget(new TargetRef("libera", "status"));
      dockable.removeTarget(TargetRef.notifications("libera"));
      dockable.removeTarget(TargetRef.channelList("libera"));
      dockable.removeTarget(new TargetRef("libera", "#unknown"));
      dockable.removeTarget(new TargetRef("libera", "nobody"));
    });

    assertEquals(before, onEdt(this::targets));
    assertEquals(List.of(), changed);
    verify(config, never()).forgetJoinedChannel(any(), any());
    verify(config, never()).forgetPrivateMessageTarget(any(), any());
  }

  private void open(boolean rememberPrivateChats) throws Exception {
    LogProperties log =
        new LogProperties(
            false, true, false, true, rememberPrivateChats, true, 0, 50_000, 250, null);
    run(() -> {
      dockable =
          ServerTreeDockableTestSupport.newDockable(
              null,
              config,
              log,
              null,
              null,
              new ConnectButton(),
              new DisconnectButton(),
              null,
              null,
              null,
              null);
      dockable.ensureNode(JAVA);
      dockable.ensureNode(KOTLIN);
      dockable.ensureNode(ALICE);
      dockable.ensureNode(BOB);
    });
    subscription = dockable.managedChannelsChangedByServer().subscribe(changed::add);
  }

  /** Returns the channels and private chats from top to bottom. */
  private List<TargetRef> chats() throws Exception {
    return onEdt(this::targets).stream().filter(ref -> !ref.isStatus() && !ref.isUiOnly()).toList();
  }

  private List<TargetRef> targets() {
    return nodes().stream()
        .map(ServerTreeDockableRemoveTargetTest::refOf)
        .filter(Objects::nonNull)
        .toList();
  }

  private TreePath path(TargetRef ref) {
    return nodes().stream()
        .filter(node -> ref.equals(refOf(node)))
        .findFirst()
        .map(node -> new TreePath(node.getPath()))
        .orElseThrow();
  }

  private List<DefaultMutableTreeNode> nodes() {
    DefaultMutableTreeNode root = (DefaultMutableTreeNode) tree(dockable).getModel().getRoot();
    return Collections.list(root.preorderEnumeration()).stream()
        .map(DefaultMutableTreeNode.class::cast)
        .toList();
  }

  private static TargetRef refOf(DefaultMutableTreeNode node) {
    return node.getUserObject() instanceof ServerTreeNodeData data ? data.ref : null;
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
}

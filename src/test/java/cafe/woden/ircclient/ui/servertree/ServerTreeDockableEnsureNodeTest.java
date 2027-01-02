package cafe.woden.ircclient.ui.servertree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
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

/** Adds chats to a real tree and checks where they go and what is remembered. */
class ServerTreeDockableEnsureNodeTest {

  private static final TargetRef JAVA = new TargetRef("libera", "#java");
  private static final TargetRef KOTLIN = new TargetRef("libera", "#kotlin");
  private static final TargetRef SCALA = new TargetRef("libera", "#scala");
  private static final TargetRef ALICE = new TargetRef("libera", "alice");
  private static final TargetRef BOB = new TargetRef("libera", "bob");
  private static final TargetRef CAROL = new TargetRef("libera", "carol");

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
  void addsChatsAtTheEndOfTheirGroupOnce() throws Exception {
    run(() -> {
      dockable.ensureNode(CAROL);
      dockable.ensureNode(SCALA);
    });

    List<TargetRef> expected = List.of(JAVA, KOTLIN, SCALA, ALICE, BOB, CAROL);
    assertEquals(expected, chats());
    assertEquals(path(JAVA).getParentPath(), path(SCALA).getParentPath());
    assertEquals(path(ALICE).getParentPath(), path(CAROL).getParentPath());
    assertEquals(List.of("libera"), changed);
    assertEquals(
        List.of("#java", "#kotlin", "#scala"),
        dockable.managedChannelsForServer("libera").stream()
            .map(ManagedChannelEntry::channel)
            .toList());

    run(() -> {
      dockable.ensureNode(CAROL);
      dockable.ensureNode(SCALA);
    });

    assertEquals(expected, chats());
    assertEquals(List.of("libera"), changed);
  }

  @Test
  void remembersPrivateChatsOnly() throws Exception {
    run(() -> {
      dockable.ensureNode(CAROL);
      dockable.ensureNode(SCALA);
      dockable.ensureNode(TargetRef.dccChat("libera", "dave"));
    });

    verify(config).rememberPrivateMessageTarget("libera", "alice");
    verify(config).rememberPrivateMessageTarget("libera", "bob");
    verify(config).rememberPrivateMessageTarget("libera", "carol");
    verify(config, times(3)).rememberPrivateMessageTarget(any(), any());
  }

  @Test
  void remembersNoPrivateChatsWhenThatIsTurnedOff() throws Exception {
    closeTree();
    clearInvocations(config);
    open(false);

    run(() -> dockable.ensureNode(CAROL));

    assertEquals(List.of(JAVA, KOTLIN, ALICE, BOB, CAROL), chats());
    verify(config, never()).rememberPrivateMessageTarget(any(), any());
  }

  @Test
  void shortensLongAddressesInLabels() throws Exception {
    TargetRef room = new TargetRef("libera", "#irc_#rust:example.org");
    TargetRef person = new TargetRef("libera", "@erin:example.org");
    TargetRef dcc = TargetRef.dccChat("libera", "dave");

    run(() -> {
      dockable.ensureNode(room);
      dockable.ensureNode(person);
      dockable.ensureNode(dcc);
    });

    assertEquals("#rust", label(room));
    assertEquals("@erin", label(person));
    assertTrue(label(dcc).contains("dave"), label(dcc));
    assertEquals("#java", label(JAVA));
  }

  @Test
  void opensTheGroupOfANewChatAndKeepsTheSelection() throws Exception {
    run(() -> {
      dockable.selectTarget(KOTLIN);
      tree(dockable).collapsePath(path(ALICE).getParentPath());
    });

    run(() -> dockable.ensureNode(CAROL));

    run(() -> {
      assertTrue(tree(dockable).isVisible(path(CAROL)));
      assertEquals(path(KOTLIN), tree(dockable).getSelectionPath());
    });
  }

  private String label(TargetRef ref) throws Exception {
    return onEdt(() ->
        ((ServerTreeNodeData)
                ((DefaultMutableTreeNode) path(ref).getLastPathComponent()).getUserObject())
            .label);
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
        .map(ServerTreeDockableEnsureNodeTest::refOf)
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

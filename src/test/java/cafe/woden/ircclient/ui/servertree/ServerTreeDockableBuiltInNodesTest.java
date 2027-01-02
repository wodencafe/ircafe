package cafe.woden.ircclient.ui.servertree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.config.IrcPropertiesTestFixtures;
import cafe.woden.ircclient.config.RuntimeConfigStoreTestFixtures;
import cafe.woden.ircclient.config.adapter.RuntimeConfigServerTreeAdapter;
import cafe.woden.ircclient.config.api.ServerEntry;
import cafe.woden.ircclient.config.runtime.RuntimeConfigStore;
import cafe.woden.ircclient.config.servers.ServerCatalog;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.controls.ConnectButton;
import cafe.woden.ircclient.ui.controls.DisconnectButton;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeData;
import io.reactivex.rxjava3.processors.PublishProcessor;
import java.awt.Component;
import java.awt.Container;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Checks in a real tree that the choice and order of built-in nodes are applied and remembered. */
class ServerTreeDockableBuiltInNodesTest {

  @TempDir Path tempDir;
  private final List<ServerTreeDockable> opened = new ArrayList<>();
  private RuntimeConfigStore config;

  @BeforeEach
  void createConfig() {
    config =
        RuntimeConfigStoreTestFixtures.storeWithServers(
            tempDir.resolve("ircafe.yml"),
            IrcPropertiesTestFixtures.server("libera"),
            IrcPropertiesTestFixtures.server("oftc"));
  }

  @AfterEach
  void closeTrees() throws Exception {
    onEdt(() -> {
      opened.forEach(ServerTreeDockable::shutdown);
      return null;
    });
  }

  @Test
  void remembersANodeHiddenOnOneServer() throws Exception {
    ServerTreeDockable first = openTree();
    onEdt(() -> {
      first.setLogViewerNodeVisibleForServer("libera", false);
      return null;
    });
    assertFalse(shows(first, TargetRef.logViewer("libera")));

    ServerTreeDockable reopened = openTree();

    assertFalse(shows(reopened, TargetRef.logViewer("libera")));
    assertTrue(shows(reopened, TargetRef.logViewer("oftc")));
    assertTrue(shows(reopened, TargetRef.notifications("libera")));
  }

  @Test
  void hidesANodeOnEveryServerAndAnnouncesIt() throws Exception {
    ServerTreeDockable dockable = openTree();
    List<Object> announced = new ArrayList<>();

    onEdt(() -> {
      dockable.addPropertyChangeListener(
          ServerTreeDockable.PROP_LOG_VIEWER_NODES_VISIBLE,
          e -> announced.add(List.of(e.getOldValue(), e.getNewValue())));
      dockable.setLogViewerNodesVisible(false);
      return null;
    });

    assertFalse(shows(dockable, TargetRef.logViewer("libera")));
    assertFalse(shows(dockable, TargetRef.logViewer("oftc")));
    assertEquals(List.of(List.of(true, false)), announced);
  }

  @Test
  void remembersTheOrderAfterMovingANode() throws Exception {
    ServerTreeDockable first = openTree();
    TargetRef ignores = TargetRef.ignores("libera");
    int before = position(first, ignores);

    onEdt(() -> {
      first.selectTarget(ignores);
      first.moveNodeUpAction().actionPerformed(null);
      return null;
    });
    assertEquals(before - 1, position(first, ignores));

    ServerTreeDockable reopened = openTree();

    assertEquals(before - 1, position(reopened, ignores));
    assertEquals(before, position(reopened, TargetRef.weechatFilters("libera")));
    assertEquals(before, position(reopened, TargetRef.ignores("oftc")));
  }

  @Test
  void putsANodeBackInItsPlaceWhenItIsShownAgain() throws Exception {
    ServerTreeDockable dockable = openTree();
    TargetRef notifications = TargetRef.notifications("libera");
    int before = position(dockable, notifications);

    onEdt(() -> {
      dockable.setNotificationsNodeVisibleForServer("libera", false);
      dockable.setNotificationsNodeVisibleForServer("libera", true);
      return null;
    });

    assertEquals(before, position(dockable, notifications));
    assertEquals("Notifications", onEdt(() -> label(node(dockable, notifications))));
  }

  @Test
  void showsDccTransfersOnlyWhileTurnedOn() throws Exception {
    ServerTreeDockable dockable = openTree();
    TargetRef transfers = TargetRef.dccTransfers("libera");
    assertFalse(shows(dockable, transfers));

    onEdt(() -> {
      dockable.setDccTransfersNodesVisible(true);
      dockable.selectTarget(transfers);
      return null;
    });
    assertTrue(shows(dockable, transfers));
    assertEquals(transfers, onEdt(dockable::selectedTargetForPersistence));

    onEdt(() -> {
      dockable.setDccTransfersNodesVisible(false);
      return null;
    });
    assertFalse(shows(dockable, transfers));
    assertEquals(new TargetRef("libera", "status"), onEdt(dockable::selectedTargetForPersistence));
  }

  @Test
  void keepsTheSelectionWhenAnotherNodeIsHidden() throws Exception {
    ServerTreeDockable dockable = openTree();
    TargetRef ignores = TargetRef.ignores("libera");

    onEdt(() -> {
      dockable.selectTarget(ignores);
      dockable.setLogViewerNodesVisible(false);
      dockable.setMonitorNodesVisible(false);
      return null;
    });

    assertEquals(ignores, onEdt(dockable::selectedTargetForPersistence));
  }

  @ParameterizedTest
  @MethodSource("visibilitySettings")
  void keepsGroupsExpandedAndSelectedWhenNodesAreShownOrHidden(
      String setting, BiConsumer<ServerTreeDockable, Boolean> setVisible) throws Exception {
    ServerTreeDockable dockable = openTree();
    TargetRef channel = new TargetRef("libera", "#java");
    List<TargetRef> broadcasts = new ArrayList<>();
    onEdt(() -> {
      dockable.ensureNode(channel);
      dockable.ensureNode(new TargetRef("libera", "alice"));
      dockable.ensureNode(new TargetRef("oftc", "#debian"));
      JTree tree = findTree(dockable);
      tree.collapsePath(new TreePath(node(dockable, TargetRef.channelList("oftc")).getPath()));
      dockable.selectTarget(channel);
      dockable.selectionStream().subscribe(broadcasts::add);
      return null;
    });
    List<String> expanded = expandedNodes(dockable);
    assertTrue(expanded.stream().anyMatch(path -> path.endsWith("Channel List")), setting);
    assertTrue(expanded.stream().anyMatch(path -> path.endsWith("Private messages")), setting);
    broadcasts.clear();

    for (boolean visible : List.of(false, true, false)) {
      onEdt(() -> {
        setVisible.accept(dockable, visible);
        return null;
      });

      assertEquals(expanded, expandedNodes(dockable), setting + " " + visible);
      assertEquals(
          new TreePath(node(dockable, channel).getPath()),
          onEdt(() -> findTree(dockable).getSelectionPath()),
          setting + " " + visible);
    }
    assertEquals(List.of(), broadcasts);
  }

  private static Stream<Arguments> visibilitySettings() {
    return Stream.of(
        setting("DCC transfers", ServerTreeDockable::setDccTransfersNodesVisible),
        setting("server", ServerTreeDockable::setServerNodesVisible),
        setting("notifications", ServerTreeDockable::setNotificationsNodesVisible),
        setting("log viewer", ServerTreeDockable::setLogViewerNodesVisible),
        setting("monitor", ServerTreeDockable::setMonitorNodesVisible),
        setting("interceptors", ServerTreeDockable::setInterceptorsNodesVisible),
        setting(
            "log viewer on one server",
            (tree, visible) -> tree.setLogViewerNodeVisibleForServer("libera", visible)));
  }

  private static Arguments setting(
      String name, BiConsumer<ServerTreeDockable, Boolean> setVisible) {
    return Arguments.of(name, setVisible);
  }

  @Test
  void keepsGroupsExpandedWhenATransferShowsItsNode() throws Exception {
    ServerTreeDockable dockable = openTree();
    onEdt(() -> {
      dockable.ensureNode(new TargetRef("libera", "#java"));
      dockable.ensureNode(new TargetRef("oftc", "#debian"));
      return null;
    });
    List<String> expanded = expandedNodes(dockable);

    onEdt(() -> {
      dockable.ensureNode(TargetRef.dccTransfers("libera"));
      return null;
    });

    assertTrue(shows(dockable, TargetRef.dccTransfers("libera")));
    assertEquals(expanded, expandedNodes(dockable));
  }

  private List<String> expandedNodes(ServerTreeDockable dockable) throws Exception {
    return onEdt(() -> {
      JTree tree = findTree(dockable);
      return IntStream.range(0, tree.getRowCount())
          .mapToObj(tree::getPathForRow)
          .filter(tree::isExpanded)
          .map(path ->
              Stream.of(path.getPath())
                  .map(DefaultMutableTreeNode.class::cast)
                  .map(n ->
                      n.getUserObject() instanceof ServerTreeNodeData data
                          ? data.label
                          : String.valueOf(n.getUserObject()))
                  .collect(Collectors.joining("/")))
          .toList();
    });
  }

  private boolean shows(ServerTreeDockable dockable, TargetRef ref) throws Exception {
    return onEdt(() -> node(dockable, ref) != null);
  }

  private int position(ServerTreeDockable dockable, TargetRef ref) throws Exception {
    return onEdt(() -> {
      DefaultMutableTreeNode node = node(dockable, ref);
      return node.getParent().getIndex(node);
    });
  }

  private static DefaultMutableTreeNode node(ServerTreeDockable dockable, TargetRef ref) {
    DefaultMutableTreeNode root = (DefaultMutableTreeNode) findTree(dockable).getModel().getRoot();
    return Collections.list(root.depthFirstEnumeration()).stream()
        .map(DefaultMutableTreeNode.class::cast)
        .filter(n -> n.getUserObject() instanceof ServerTreeNodeData data && ref.equals(data.ref))
        .findFirst()
        .orElse(null);
  }

  private static String label(DefaultMutableTreeNode node) {
    return ((ServerTreeNodeData) node.getUserObject()).label;
  }

  private static JTree findTree(Container container) {
    for (Component child : container.getComponents()) {
      if (child instanceof JTree tree) return tree;
      if (child instanceof Container nested) {
        JTree tree = findTree(nested);
        if (tree != null) return tree;
      }
    }
    return null;
  }

  private ServerTreeDockable openTree() throws Exception {
    PublishProcessor<List<ServerEntry>> catalogUpdates = PublishProcessor.create();
    ServerCatalog catalog = mock(ServerCatalog.class);
    when(catalog.entries()).thenReturn(List.of());
    when(catalog.updates()).thenReturn(catalogUpdates);
    ServerTreeDockable dockable =
        onEdt(() ->
            ServerTreeDockableTestSupport.newDockable(
                catalog,
                new RuntimeConfigServerTreeAdapter(config),
                null,
                null,
                null,
                new ConnectButton(),
                new DisconnectButton(),
                null,
                null,
                null,
                null));
    opened.add(dockable);
    onEdt(() -> null);
    catalogUpdates.onNext(
        Stream.of("libera", "oftc")
            .map(id -> ServerEntry.persistent(IrcPropertiesTestFixtures.server(id)))
            .toList());
    onEdt(() -> null);
    onEdt(() -> null);
    return dockable;
  }

  private static <T> T onEdt(Callable<T> action) throws Exception {
    FutureTask<T> task = new FutureTask<>(action);
    SwingUtilities.invokeLater(task);
    return task.get();
  }
}

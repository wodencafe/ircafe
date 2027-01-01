package cafe.woden.ircclient.ui.servertree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.ConnectionState;
import cafe.woden.ircclient.config.IrcPropertiesTestFixtures;
import cafe.woden.ircclient.config.api.ServerEntry;
import cafe.woden.ircclient.config.servers.ServerCatalog;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.controls.ConnectButton;
import cafe.woden.ircclient.ui.controls.DisconnectButton;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeData;
import io.reactivex.rxjava3.processors.PublishProcessor;
import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.Consumer;
import java.util.stream.Stream;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.event.TreeModelEvent;
import javax.swing.event.TreeModelListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Checks in a real tree that news about a connection reaches the server's row and the header. */
class ServerTreeDockableConnectionStatusTest {

  private static final Instant CONNECTED_AT = Instant.parse("2026-01-02T03:04:05Z");

  private final ConnectButton connect = new ConnectButton();
  private final DisconnectButton disconnect = new DisconnectButton();
  private ServerTreeDockable dockable;

  @BeforeEach
  void openTree() throws Exception {
    PublishProcessor<List<ServerEntry>> catalogUpdates = PublishProcessor.create();
    ServerCatalog catalog = mock(ServerCatalog.class);
    when(catalog.entries()).thenReturn(List.of());
    when(catalog.updates()).thenReturn(catalogUpdates);
    dockable =
        onEdt(() ->
            ServerTreeDockableTestSupport.newDockable(
                catalog, null, null, null, null, connect, disconnect, null, null, null, null));
    onEdt(() -> null);
    catalogUpdates.onNext(
        Stream.of("libera", "oftc")
            .map(id -> ServerEntry.persistent(IrcPropertiesTestFixtures.server(id)))
            .toList());
    onEdt(() -> null);
    onEdt(() -> null);
  }

  @AfterEach
  void closeTree() throws Exception {
    onEdt(() -> {
      dockable.shutdown();
      return null;
    });
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("connectionNews")
  void redrawsOnlyTheServerThatChanged(String news, Consumer<ServerTreeDockable> report)
      throws Exception {
    List<Object> redrawn = redrawnNodes();

    onEdt(() -> {
      report.accept(dockable);
      return null;
    });

    assertEquals(List.of(serverNode("libera")), redrawn);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("connectionNews")
  void ignoresRepeatedNews(String news, Consumer<ServerTreeDockable> report) throws Exception {
    onEdt(() -> {
      report.accept(dockable);
      return null;
    });
    List<Object> redrawn = redrawnNodes();

    onEdt(() -> {
      report.accept(dockable);
      return null;
    });

    assertEquals(List.of(), redrawn);
  }

  private static Stream<Arguments> connectionNews() {
    return Stream.of(
        news("desired online", tree -> tree.setServerDesiredOnline("libera", true)),
        news("error", tree -> tree.setServerConnectionDiagnostics("libera", "timeout", null)),
        news(
            "identity",
            tree ->
                tree.setServerConnectedIdentity(
                    "libera", "irc.libera.chat", 6697, "alice", CONNECTED_AT)),
        news(
            "capability",
            tree -> tree.setServerIrcv3Capability("libera", "server-time", "ACK", true)),
        news("ISUPPORT", tree -> tree.setServerIsupportToken("libera", "NICKLEN", "32")),
        news(
            "version",
            tree -> tree.setServerVersionDetails("libera", "host", "solanum-1.0", "i", "nt")));
  }

  private static Arguments news(String name, Consumer<ServerTreeDockable> report) {
    return Arguments.of(name, report);
  }

  @Test
  void showsTheConnectionStateAndErrorInTheTooltip() throws Exception {
    List<Object> redrawn = redrawnNodes();

    onEdt(() -> {
      dockable.setServerConnectionState("libera", ConnectionState.CONNECTED);
      dockable.setServerConnectionDiagnostics("oftc", "timeout", null);
      return null;
    });

    assertTrue(dockable.isServerConnected("libera"));
    assertFalse(dockable.isServerConnected("oftc"));
    assertEquals(List.of(serverNode("libera"), serverNode("oftc")), redrawn);
    assertTrue(tooltip("libera").contains("Connected"), tooltip("libera"));
    assertFalse(tooltip("libera").contains("timeout"), tooltip("libera"));
    assertTrue(tooltip("oftc").contains("Last error: timeout"), tooltip("oftc"));
  }

  @Test
  void showsTheStatusAndTheAvailableActionsInTheHeader() throws Exception {
    assertEquals(
        List.of(true, false), onEdt(() -> List.of(connect.isEnabled(), disconnect.isEnabled())));

    onEdt(() -> {
      dockable.setStatusText("1 of 2 connected");
      dockable.setConnectionControlsEnabled(false, true);
      return null;
    });

    assertEquals(
        List.of(false, true), onEdt(() -> List.of(connect.isEnabled(), disconnect.isEnabled())));
    assertTrue(onEdt(connect::getToolTipText).contains("1 of 2 connected"));
    assertTrue(onEdt(disconnect::getToolTipText).contains("1 of 2 connected"));
  }

  private List<Object> redrawnNodes() throws Exception {
    List<Object> redrawn = new ArrayList<>();
    onEdt(() -> {
      findTree(dockable)
          .getModel()
          .addTreeModelListener(
              new TreeModelListener() {
                @Override
                public void treeNodesChanged(TreeModelEvent event) {
                  redrawn.addAll(List.of(event.getChildren()));
                }

                @Override
                public void treeNodesInserted(TreeModelEvent event) {}

                @Override
                public void treeNodesRemoved(TreeModelEvent event) {}

                @Override
                public void treeStructureChanged(TreeModelEvent event) {}
              });
      return null;
    });
    return redrawn;
  }

  private DefaultMutableTreeNode serverNode(String serverId) throws Exception {
    TargetRef status = new TargetRef(serverId, "status");
    return onEdt(() -> {
      DefaultMutableTreeNode root =
          (DefaultMutableTreeNode) findTree(dockable).getModel().getRoot();
      return Collections.list(root.depthFirstEnumeration()).stream()
          .map(DefaultMutableTreeNode.class::cast)
          .filter(
              n -> n.getUserObject() instanceof ServerTreeNodeData data && status.equals(data.ref))
          .map(n -> n.getPath()[2])
          .map(DefaultMutableTreeNode.class::cast)
          .findFirst()
          .orElseThrow();
    });
  }

  private String tooltip(String serverId) throws Exception {
    DefaultMutableTreeNode node = serverNode(serverId);
    return onEdt(() -> {
      JTree tree = findTree(dockable);
      Rectangle bounds = tree.getPathBounds(new TreePath(node.getPath()));
      return tree.getToolTipText(
          new MouseEvent(
              tree,
              MouseEvent.MOUSE_MOVED,
              0,
              0,
              bounds.x + bounds.width / 3,
              bounds.y + bounds.height / 2,
              1,
              false));
    });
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

  private static <T> T onEdt(Callable<T> action) throws Exception {
    FutureTask<T> task = new FutureTask<>(action);
    SwingUtilities.invokeLater(task);
    return task.get();
  }
}

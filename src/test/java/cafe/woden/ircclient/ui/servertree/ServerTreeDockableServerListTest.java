package cafe.woden.ircclient.ui.servertree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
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
import io.reactivex.rxjava3.disposables.Disposable;
import io.reactivex.rxjava3.processors.PublishProcessor;
import java.awt.Component;
import java.awt.Container;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.stream.Collectors;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Adds and removes servers while something is selected in a real tree. */
class ServerTreeDockableServerListTest {

  private static final ServerEntry LIBERA = server("libera");
  private static final ServerEntry OFTC = server("oftc");
  private static final String CAT = "IRC/libera/Channel List/#cat";

  private final PublishProcessor<List<ServerEntry>> updates = PublishProcessor.create();
  private final List<TargetRef> announced = new CopyOnWriteArrayList<>();
  private final ServerCatalog catalog = mock(ServerCatalog.class);
  private ServerTreeDockable dockable;
  private JTree tree;
  private Disposable selections;

  @BeforeEach
  void openTree() throws Exception {
    when(catalog.entries()).thenReturn(List.of());
    when(catalog.updates()).thenReturn(updates.onBackpressureBuffer());
    when(catalog.containsId(anyString())).thenReturn(true);
    when(catalog.findEntry(anyString())).thenReturn(Optional.empty());
    run(() -> {
      dockable =
          ServerTreeDockableTestSupport.newDockable(
              catalog,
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
      tree = tree(dockable);
    });
    update(LIBERA, OFTC);
    run(() -> {
      for (String server : List.of("libera", "oftc")) {
        dockable.ensureNode(new TargetRef(server, "#cat"));
        dockable.ensureNode(new TargetRef(server, "alice"));
      }
      tree.collapsePath(find("IRC/oftc"));
    });
    selections = dockable.selectionStream().subscribe(announced::add);
  }

  @AfterEach
  void closeTree() throws Exception {
    selections.dispose();
    run(() -> dockable.shutdown());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        CAT,
        "IRC/libera",
        "IRC/libera/Private messages",
        "IRC/libera/Other/Monitor",
        "Application/Unhandled Errors"
      })
  void keepsWhatIsSelectedAndExpandedWhenTheListChanges(String selected) throws Exception {
    select(selected);
    Set<String> expanded = expanded();

    update(LIBERA, OFTC, server("efnet"));
    expanded.add("IRC/efnet");
    assertUnchanged(selected, expanded);

    update(LIBERA, OFTC);
    expanded.remove("IRC/efnet");
    assertUnchanged(selected, expanded);
  }

  @Test
  void keepsWhatIsSelectedAndExpandedWhenAMessageAddsItsServer() throws Exception {
    select(CAT);
    Set<String> expanded = expanded();

    run(() -> dockable.ensureNode(new TargetRef("efnet", "#new")));

    expanded.addAll(List.of("IRC/efnet", "IRC/efnet/Channel List"));
    assertUnchanged(CAT, expanded);
  }

  @Test
  void keepsWhatIsSelectedAndExpandedWhenABouncerAddsANetwork() throws Exception {
    select("IRC/libera/Private messages");
    Set<String> expanded = expanded();

    update(
        LIBERA,
        OFTC,
        ServerEntry.ephemeral(IrcPropertiesTestFixtures.server("soju:libera:efnet"), "libera"));

    assertEquals("IRC/libera/Private messages", selected());
    Set<String> closed = new TreeSet<>(expanded);
    closed.removeAll(expanded());
    assertEquals(Set.of(), closed);
    assertEquals(List.of(), announced);
  }

  @Test
  void movesToAnotherServerWhenTheSelectedOneIsRemoved() throws Exception {
    select(CAT);

    update(OFTC);

    assertEquals("IRC/oftc", selected().substring(0, "IRC/oftc".length()));
    assertEquals(List.of(new TargetRef("oftc", "status")), announced);
  }

  @Test
  void selectsTheFirstServerAddedAfterAllWereRemoved() throws Exception {
    select(CAT);

    update();
    assertEquals("IRC", selected());

    update(OFTC);
    assertEquals("IRC/oftc", selected().substring(0, "IRC/oftc".length()));
  }

  @Test
  void keepsTheOnlyServerAwayAfterItWasRemoved() throws Exception {
    when(catalog.containsId(anyString())).thenReturn(false);
    update();

    run(() -> {
      dockable.ensureNode(new TargetRef("libera", "#cat"));
      dockable.ensureNode(new TargetRef("libera", "status"));
      dockable.ensureNode(new TargetRef("libera", "alice"));
    });

    assertFalse(shown("IRC/libera"));
  }

  @Test
  void showsAPlaceholderForMessagesWhenThereAreNoServers() throws Exception {
    when(catalog.containsId(anyString())).thenReturn(false);
    update();

    run(() -> dockable.ensureNode(new TargetRef("default", "status")));

    assertTrue(shown("IRC/default"));
  }

  @Test
  void forgetsARemovedServer() throws Exception {
    TargetRef libera = new TargetRef("libera", "#cat");
    TargetRef oftc = new TargetRef("oftc", "#cat");
    run(() -> {
      for (TargetRef channel : List.of(libera, oftc)) {
        dockable.setServerConnectionState(channel.serverId(), ConnectionState.CONNECTED);
        dockable.setChannelMuted(channel, true);
      }
    });

    update(OFTC);
    update(LIBERA, OFTC);

    assertFalse(onEdt(() -> dockable.isServerConnected("libera")));
    assertFalse(shown(CAT));
    assertTrue(onEdt(() -> dockable.isServerConnected("oftc")));
    assertTrue(shown("IRC/oftc/Channel List/#cat"));

    run(() -> dockable.ensureNode(libera));
    assertTrue(shown(CAT));
    assertFalse(onEdt(() -> dockable.isChannelMuted(libera)));
    assertTrue(onEdt(() -> dockable.isChannelMuted(oftc)));
  }

  @Test
  void putsAllChannelsOfAServerInItsOneChannelList() throws Exception {
    run(() -> dockable.ensureNode(new TargetRef("libera", "#dog")));
    update(LIBERA, OFTC, server("efnet"));
    run(() -> dockable.ensureNode(new TargetRef("efnet", "#dog")));

    assertEquals(
        List.of(
            "IRC/efnet/Channel List",
            "IRC/efnet/Channel List/#dog",
            "IRC/libera/Channel List",
            CAT,
            "IRC/libera/Channel List/#dog",
            "IRC/oftc/Channel List",
            "IRC/oftc/Channel List/#cat"),
        onEdt(() ->
            paths().stream()
                .map(ServerTreeDockableServerListTest::text)
                .filter(path -> path.contains("/Channel List"))
                .sorted()
                .toList()));
  }

  private boolean shown(String path) throws Exception {
    return onEdt(() -> paths().stream().anyMatch(shown -> path.equals(text(shown))));
  }

  private void assertUnchanged(String selected, Set<String> expanded) throws Exception {
    assertEquals(selected, selected());
    assertEquals(expanded, expanded());
    assertEquals(List.of(), announced);
  }

  private void update(ServerEntry... entries) throws Exception {
    updates.onNext(List.of(entries));
    // The tree handles the list on the EDT, then may select something in a later event.
    run(() -> {});
    run(() -> {});
  }

  private void select(String path) throws Exception {
    run(() -> tree.setSelectionPath(find(path)));
    announced.clear();
  }

  private String selected() throws Exception {
    return onEdt(() -> tree.getSelectionPath() == null ? "" : text(tree.getSelectionPath()));
  }

  private Set<String> expanded() throws Exception {
    return onEdt(() ->
        paths().stream()
            .filter(path -> tree.isExpanded(path))
            .map(ServerTreeDockableServerListTest::text)
            .collect(Collectors.toCollection(TreeSet::new)));
  }

  private TreePath find(String text) {
    return paths().stream().filter(path -> text.equals(text(path))).findFirst().orElseThrow();
  }

  private List<TreePath> paths() {
    DefaultMutableTreeNode root = (DefaultMutableTreeNode) tree.getModel().getRoot();
    return Collections.list(root.preorderEnumeration()).stream()
        .map(node -> new TreePath(((DefaultMutableTreeNode) node).getPath()))
        .toList();
  }

  /** Returns the labels from below the root to the node, such as "IRC/libera". */
  private static String text(TreePath path) {
    return Arrays.stream(path.getPath())
        .skip(1)
        .map(node -> ((DefaultMutableTreeNode) node).getUserObject())
        .map(value -> value instanceof ServerTreeNodeData data ? data.label : value.toString())
        .collect(Collectors.joining("/"));
  }

  private static ServerEntry server(String id) {
    return ServerEntry.persistent(IrcPropertiesTestFixtures.server(id));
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

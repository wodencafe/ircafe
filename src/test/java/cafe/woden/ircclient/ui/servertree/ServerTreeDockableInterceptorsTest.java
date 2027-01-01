package cafe.woden.ircclient.ui.servertree;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.config.IrcPropertiesTestFixtures;
import cafe.woden.ircclient.config.RuntimeConfigStoreTestFixtures;
import cafe.woden.ircclient.config.adapter.RuntimeConfigServerTreeAdapter;
import cafe.woden.ircclient.config.api.ServerEntry;
import cafe.woden.ircclient.config.runtime.RuntimeConfigStore;
import cafe.woden.ircclient.config.servers.ServerCatalog;
import cafe.woden.ircclient.interceptors.api.InterceptorStorePort.Change;
import cafe.woden.ircclient.interceptors.api.InterceptorStorePort.ScopedInterceptorRef;
import cafe.woden.ircclient.interceptors.internal.InterceptorStore;
import cafe.woden.ircclient.model.InterceptorDefinition;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.controls.ConnectButton;
import cafe.woden.ircclient.ui.controls.DisconnectButton;
import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeData;
import io.reactivex.rxjava3.processors.PublishProcessor;
import io.reactivex.rxjava3.subscribers.TestSubscriber;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Shows saved interceptors in a real tree as servers are added. */
class ServerTreeDockableInterceptorsTest {

  private static final TargetRef AUDIT = TargetRef.interceptor("libera", "audit");
  private static final TargetRef WATCHER = TargetRef.interceptor("oftc", "watcher");

  @TempDir Path tempDir;

  private final PublishProcessor<List<ServerEntry>> catalogUpdates = PublishProcessor.create();
  private final PublishProcessor<Change> changes = PublishProcessor.create();
  private final InterceptorStore interceptors = mock(InterceptorStore.class);
  private final AtomicReference<InterceptorDefinition> audit = new AtomicReference<>();
  private RuntimeConfigStore config;
  private ServerTreeDockable dockable;

  @BeforeEach
  void saveInterceptors() {
    config = RuntimeConfigStoreTestFixtures.store(tempDir.resolve("ircafe.yml"));
    when(interceptors.changes()).thenReturn(changes);
    when(interceptors.listInterceptorRefsForBaseServer(any())).thenReturn(List.of());
    when(interceptors.interceptor("libera", "audit")).thenAnswer(call -> audit.get());
    save("libera", "audit", "Audit", 2);
    save("oftc", "watcher", "Watcher", 0);
  }

  @AfterEach
  void closeTree() throws Exception {
    onEdt(() -> {
      dockable.shutdown();
      return null;
    });
  }

  @Test
  void showsSavedInterceptorsWhenTheirServerIsAdded() throws Exception {
    openTree("libera");
    assertEquals("Audit", data(AUDIT).label);
    assertEquals(2, data(AUDIT).unread);
    assertEquals(TargetRef.interceptorsGroup("libera"), parentRef(AUDIT));
    assertFalse(shown(WATCHER));

    setServers("libera", "oftc");
    assertEquals("Watcher", data(WATCHER).label);
    assertEquals(TargetRef.interceptorsGroup("oftc"), parentRef(WATCHER));
  }

  @Test
  void showsInterceptorsOfAQuasselNetworkOnce() throws Exception {
    when(interceptors.listInterceptorRefsForBaseServer("core"))
        .thenReturn(
            List.of(
                new ScopedInterceptorRef("core{net:work}", "spam"),
                new ScopedInterceptorRef("core{net:work}", " spam "),
                new ScopedInterceptorRef("core{net:work}", " "),
                new ScopedInterceptorRef("core", "links")));
    when(interceptors.interceptorName("core{net:work}", "spam")).thenReturn("Spam");
    when(interceptors.interceptorName("core", "links")).thenReturn("Links");

    openTree("core");

    assertEquals("Spam", data(TargetRef.interceptor("core", "spam", "work")).label);
    assertEquals("Links", data(TargetRef.interceptor("core", "links")).label);
    assertEquals(
        2, nodes().stream().filter(ServerTreeDockableInterceptorsTest::isInterceptor).count());
  }

  @Test
  void showsWhichInterceptorsArePaused() throws Exception {
    openTree("libera");
    int[] whenMissing = iconPixels(AUDIT);

    audit.set(definition(true));
    int[] whenEnabled = iconPixels(AUDIT);
    assertArrayEquals(whenMissing, whenEnabled);

    audit.set(definition(false));
    assertFalse(Arrays.equals(whenEnabled, iconPixels(AUDIT)));
  }

  @Test
  void pausesAndResumesAnInterceptorFromTheMenu() throws Exception {
    when(interceptors.setInterceptorEnabled(any(), any(), anyBoolean()))
        .thenAnswer(call -> {
          audit.set(definition(call.getArgument(2)));
          return true;
        });
    openTree("libera");
    assertFalse(menuItem(AUDIT, "serverTree.targetMenu.disableInterceptor").isEnabled());

    audit.set(definition(true));
    int[] whenEnabled = iconPixels(AUDIT);
    click(menuItem(AUDIT, "serverTree.targetMenu.disableInterceptor"));
    verify(interceptors).setInterceptorEnabled("libera", "audit", false);
    assertFalse(Arrays.equals(whenEnabled, iconPixels(AUDIT)));

    click(menuItem(AUDIT, "serverTree.targetMenu.enableInterceptor"));
    verify(interceptors).setInterceptorEnabled("libera", "audit", true);
    assertArrayEquals(whenEnabled, iconPixels(AUDIT));
  }

  @Test
  void showsNewNamesAndCountsWhenAnInterceptorChanges() throws Exception {
    openTree("libera");

    save("libera", "audit", "Renamed", 5);
    changes.onNext(new Change("libera", "audit"));
    onEdt(() -> null);
    onEdt(() -> null);

    assertEquals("Renamed", data(AUDIT).label);
    assertEquals(5, data(AUDIT).unread);
  }

  @Test
  void clearsTheHitsOfARemovedServer() throws Exception {
    openTree("libera", "oftc");

    setServers("oftc");

    verify(interceptors).clearServerHits("libera");
    verify(interceptors, never()).clearServerHits("oftc");
    assertFalse(shown(AUDIT));
  }

  @Test
  void selectsTheRememberedInterceptorOnlyAfterAllServersAreShown() throws Exception {
    config.rememberLastSelectedTarget(AUDIT.serverId(), AUDIT.target());

    openTree();
    TestSubscriber<TargetRef> selections = dockable.selectionStream().test();
    setServers("libera", "oftc");

    assertEquals(AUDIT, selections.values().getLast());
    assertEquals(1, selections.values().stream().filter(AUDIT::equals).count());
    selections.cancel();
  }

  @Test
  void worksWithoutAnInterceptorStore() throws Exception {
    openTreeWith(null, "libera");

    assertEquals(
        0, nodes().stream().filter(ServerTreeDockableInterceptorsTest::isInterceptor).count());
  }

  private void save(String serverId, String id, String name, int hits) {
    when(interceptors.listInterceptorRefsForBaseServer(serverId))
        .thenReturn(List.of(new ScopedInterceptorRef(serverId, id)));
    when(interceptors.interceptorName(serverId, id)).thenReturn(name);
    when(interceptors.hitCount(serverId, id)).thenReturn(hits);
  }

  private static InterceptorDefinition definition(boolean enabled) {
    InterceptorDefinition definition = mock(InterceptorDefinition.class);
    when(definition.enabled()).thenReturn(enabled);
    return definition;
  }

  private void openTree(String... serverIds) throws Exception {
    openTreeWith(interceptors, serverIds);
  }

  private void openTreeWith(InterceptorStore store, String... serverIds) throws Exception {
    ServerCatalog catalog = mock(ServerCatalog.class);
    when(catalog.entries()).thenReturn(entries(serverIds));
    when(catalog.updates()).thenReturn(catalogUpdates);
    dockable =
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
                store,
                null,
                null));
    onEdt(() -> null);
  }

  private void setServers(String... serverIds) throws Exception {
    catalogUpdates.onNext(entries(serverIds));
    onEdt(() -> null);
    onEdt(() -> null);
  }

  private static List<ServerEntry> entries(String... serverIds) {
    return Arrays.stream(serverIds)
        .map(id -> ServerEntry.persistent(IrcPropertiesTestFixtures.server(id)))
        .toList();
  }

  private ServerTreeNodeData data(TargetRef ref) throws Exception {
    return (ServerTreeNodeData) node(ref).getUserObject();
  }

  private TargetRef parentRef(TargetRef ref) throws Exception {
    DefaultMutableTreeNode parent = (DefaultMutableTreeNode) node(ref).getParent();
    return ((ServerTreeNodeData) parent.getUserObject()).ref;
  }

  private boolean shown(TargetRef ref) throws Exception {
    return nodes().stream().anyMatch(node -> refersTo(node, ref));
  }

  private int[] iconPixels(TargetRef ref) throws Exception {
    DefaultMutableTreeNode node = node(ref);
    return onEdt(() -> {
      JTree tree = tree(dockable);
      JLabel cell =
          (JLabel)
              tree.getCellRenderer()
                  .getTreeCellRendererComponent(tree, node, false, false, true, 0, false);
      Icon icon = cell.getIcon();
      BufferedImage image =
          new BufferedImage(icon.getIconWidth(), icon.getIconHeight(), BufferedImage.TYPE_INT_ARGB);
      Graphics2D graphics = image.createGraphics();
      icon.paintIcon(cell, graphics, 0, 0);
      graphics.dispose();
      return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    });
  }

  private JMenuItem menuItem(TargetRef ref, String textKey) throws Exception {
    String text = UiMessages.bundledDefaults().text(textKey);
    TreePath path = new TreePath(node(ref).getPath());
    return onEdt(() ->
        Arrays.stream(menu(path).getComponents())
            .filter(JMenuItem.class::isInstance)
            .map(JMenuItem.class::cast)
            .filter(item -> text.equals(item.getText()))
            .findFirst()
            .orElseThrow());
  }

  @SuppressWarnings("unchecked")
  private JPopupMenu menu(TreePath path) throws ReflectiveOperationException {
    Field builder = ServerTreeDockable.class.getDeclaredField("contextMenuBuilder");
    builder.setAccessible(true);
    return ((Function<TreePath, JPopupMenu>) builder.get(dockable)).apply(path);
  }

  private static void click(JMenuItem item) throws Exception {
    onEdt(() -> {
      item.doClick();
      return null;
    });
  }

  private DefaultMutableTreeNode node(TargetRef ref) throws Exception {
    return nodes().stream().filter(node -> refersTo(node, ref)).findFirst().orElseThrow();
  }

  private List<DefaultMutableTreeNode> nodes() throws Exception {
    return onEdt(() -> {
      DefaultMutableTreeNode root = (DefaultMutableTreeNode) tree(dockable).getModel().getRoot();
      return Collections.list(root.preorderEnumeration()).stream()
          .map(DefaultMutableTreeNode.class::cast)
          .toList();
    });
  }

  private static boolean refersTo(DefaultMutableTreeNode node, TargetRef ref) {
    return node.getUserObject() instanceof ServerTreeNodeData data && ref.equals(data.ref);
  }

  private static boolean isInterceptor(DefaultMutableTreeNode node) {
    return node.getUserObject() instanceof ServerTreeNodeData data
        && data.ref != null
        && data.ref.isInterceptor();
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

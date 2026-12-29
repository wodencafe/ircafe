package cafe.woden.ircclient.ui.servertree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.config.IrcPropertiesTestFixtures;
import cafe.woden.ircclient.config.RuntimeConfigStoreTestFixtures;
import cafe.woden.ircclient.config.adapter.RuntimeConfigServerTreeAdapter;
import cafe.woden.ircclient.config.api.ServerTreeLayoutConfigPort.ServerTreeBuiltInLayout;
import cafe.woden.ircclient.config.api.ServerTreeLayoutConfigPort.ServerTreeBuiltInLayoutNode;
import cafe.woden.ircclient.config.api.ServerTreeLayoutConfigPort.ServerTreeRootSiblingNode;
import cafe.woden.ircclient.config.api.ServerTreeLayoutConfigPort.ServerTreeRootSiblingOrder;
import cafe.woden.ircclient.config.runtime.RuntimeConfigStore;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.controls.ConnectButton;
import cafe.woden.ircclient.ui.controls.DisconnectButton;
import cafe.woden.ircclient.ui.servertree.composition.ServerTreeBuiltInNodes;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServerTreeDockableBuiltInLayoutPerServerTest {

  @TempDir Path tempDir;

  @Test
  void defaultLayoutPlacesMovableBuiltInsUnderOther() throws Exception {
    onEdt(
        () -> {
          try {
            ServerTreeDockable dockable = newDockable(null);
            invokeAddServerRoot(dockable, "libera");

            Object serverNodes = serverNodes(dockable, "libera");
            DefaultMutableTreeNode serverNode = nodeField(serverNodes, "serverNode");
            DefaultMutableTreeNode otherNode = nodeField(serverNodes, "otherNode");
            DefaultMutableTreeNode monitorNode = nodeField(serverNodes, "monitorNode");
            DefaultMutableTreeNode interceptorsNode = nodeField(serverNodes, "interceptorsNode");

            assertNotNull(serverNode);
            assertNotNull(otherNode);
            assertNotNull(monitorNode);
            assertNotNull(interceptorsNode);

            assertEquals(
                otherNode, leafNode(dockable, new TargetRef("libera", "status")).getParent());
            assertEquals(
                otherNode, leafNode(dockable, TargetRef.notifications("libera")).getParent());
            assertEquals(otherNode, leafNode(dockable, TargetRef.logViewer("libera")).getParent());
            assertEquals(
                otherNode, leafNode(dockable, TargetRef.weechatFilters("libera")).getParent());
            assertEquals(otherNode, leafNode(dockable, TargetRef.ignores("libera")).getParent());
            assertEquals(otherNode, monitorNode.getParent());
            assertEquals(otherNode, interceptorsNode.getParent());
            assertEquals(
                serverNode, leafNode(dockable, TargetRef.channelList("libera")).getParent());
          } catch (Exception e) {
            throw new RuntimeException(e);
          }
        });
  }

  @Test
  void persistedLayoutPlacesConfiguredBuiltInsAtServerLevel() throws Exception {
    Path cfg = tempDir.resolve("ircafe.yml");
    RuntimeConfigStore runtime =
        RuntimeConfigStoreTestFixtures.storeWithServers(cfg, server("libera"));
    runtime.rememberServerTreeBuiltInLayout(
        "libera",
        new ServerTreeBuiltInLayout(
            List.of(ServerTreeBuiltInLayoutNode.SERVER, ServerTreeBuiltInLayoutNode.MONITOR),
            List.of(
                ServerTreeBuiltInLayoutNode.NOTIFICATIONS,
                ServerTreeBuiltInLayoutNode.LOG_VIEWER,
                ServerTreeBuiltInLayoutNode.FILTERS,
                ServerTreeBuiltInLayoutNode.IGNORES,
                ServerTreeBuiltInLayoutNode.INTERCEPTORS)));

    onEdt(
        () -> {
          try {
            ServerTreeDockable dockable = newDockable(runtime);
            invokeAddServerRoot(dockable, "libera");

            Object serverNodes = serverNodes(dockable, "libera");
            DefaultMutableTreeNode serverNode = nodeField(serverNodes, "serverNode");
            DefaultMutableTreeNode otherNode = nodeField(serverNodes, "otherNode");
            DefaultMutableTreeNode monitorNode = nodeField(serverNodes, "monitorNode");
            DefaultMutableTreeNode interceptorsNode = nodeField(serverNodes, "interceptorsNode");

            assertEquals(
                serverNode, leafNode(dockable, new TargetRef("libera", "status")).getParent());
            assertEquals(serverNode, monitorNode.getParent());
            assertEquals(otherNode, interceptorsNode.getParent());
          } catch (Exception e) {
            throw new RuntimeException(e);
          }
        });
  }

  @Test
  void movingBuiltInOutOfOtherPersistsLayoutForServer() throws Exception {
    Path cfg = tempDir.resolve("ircafe.yml");
    RuntimeConfigStore runtime =
        RuntimeConfigStoreTestFixtures.storeWithServers(cfg, server("libera"));

    onEdt(
        () -> {
          try {
            ServerTreeDockable dockable = newDockable(runtime);
            invokeAddServerRoot(dockable, "libera");

            Object serverNodes = serverNodes(dockable, "libera");
            DefaultMutableTreeNode serverNode = nodeField(serverNodes, "serverNode");
            DefaultMutableTreeNode otherNode = nodeField(serverNodes, "otherNode");
            DefaultMutableTreeNode statusNode =
                leafNode(dockable, new TargetRef("libera", "status"));
            DefaultTreeModel model = model(dockable);

            model.removeNodeFromParent(statusNode);
            int insertIdx = serverNode.getIndex(otherNode);
            model.insertNodeInto(statusNode, serverNode, Math.max(0, insertIdx));

            invokePersistBuiltInLayoutFromTree(dockable, "libera");

            ServerTreeBuiltInLayout persisted =
                runtime.readServerTreeBuiltInLayoutByServer().get("libera");
            assertNotNull(persisted);
            assertEquals(ServerTreeBuiltInLayoutNode.SERVER, persisted.rootOrder().get(0));
          } catch (Exception e) {
            throw new RuntimeException(e);
          }
        });
  }

  @Test
  void persistedRootSiblingOrderReordersTopLevelServerSiblings() throws Exception {
    Path cfg = tempDir.resolve("ircafe.yml");
    RuntimeConfigStore runtime =
        RuntimeConfigStoreTestFixtures.storeWithServers(cfg, server("libera"));
    runtime.rememberServerTreeBuiltInLayout(
        "libera",
        new ServerTreeBuiltInLayout(
            List.of(ServerTreeBuiltInLayoutNode.NOTIFICATIONS),
            List.of(
                ServerTreeBuiltInLayoutNode.SERVER,
                ServerTreeBuiltInLayoutNode.LOG_VIEWER,
                ServerTreeBuiltInLayoutNode.FILTERS,
                ServerTreeBuiltInLayoutNode.IGNORES,
                ServerTreeBuiltInLayoutNode.MONITOR,
                ServerTreeBuiltInLayoutNode.INTERCEPTORS)));
    runtime.rememberServerTreeRootSiblingOrder(
        "libera",
        new ServerTreeRootSiblingOrder(
            List.of(
                ServerTreeRootSiblingNode.OTHER,
                ServerTreeRootSiblingNode.PRIVATE_MESSAGES,
                ServerTreeRootSiblingNode.CHANNEL_LIST,
                ServerTreeRootSiblingNode.NOTIFICATIONS)));

    onEdt(
        () -> {
          try {
            ServerTreeDockable dockable = newDockable(runtime);
            invokeAddServerRoot(dockable, "libera");

            Object serverNodes = serverNodes(dockable, "libera");
            DefaultMutableTreeNode serverNode = nodeField(serverNodes, "serverNode");
            DefaultMutableTreeNode pmNode = nodeField(serverNodes, "pmNode");
            DefaultMutableTreeNode otherNode = nodeField(serverNodes, "otherNode");
            DefaultMutableTreeNode notificationsNode =
                leafNode(dockable, TargetRef.notifications("libera"));
            DefaultMutableTreeNode channelListNode =
                leafNode(dockable, TargetRef.channelList("libera"));

            assertEquals(0, serverNode.getIndex(otherNode));
            assertEquals(1, serverNode.getIndex(pmNode));
            assertEquals(2, serverNode.getIndex(channelListNode));
            assertEquals(3, serverNode.getIndex(notificationsNode));
          } catch (Exception e) {
            throw new RuntimeException(e);
          }
        });
  }

  @Test
  void persistingRootSiblingOrderTracksCurrentServerTreeOrder() throws Exception {
    Path cfg = tempDir.resolve("ircafe.yml");
    RuntimeConfigStore runtime =
        RuntimeConfigStoreTestFixtures.storeWithServers(cfg, server("libera"));
    runtime.rememberServerTreeBuiltInLayout(
        "libera",
        new ServerTreeBuiltInLayout(
            List.of(ServerTreeBuiltInLayoutNode.NOTIFICATIONS),
            List.of(
                ServerTreeBuiltInLayoutNode.SERVER,
                ServerTreeBuiltInLayoutNode.LOG_VIEWER,
                ServerTreeBuiltInLayoutNode.FILTERS,
                ServerTreeBuiltInLayoutNode.IGNORES,
                ServerTreeBuiltInLayoutNode.MONITOR,
                ServerTreeBuiltInLayoutNode.INTERCEPTORS)));

    onEdt(
        () -> {
          try {
            ServerTreeDockable dockable = newDockable(runtime);
            invokeAddServerRoot(dockable, "libera");

            Object serverNodes = serverNodes(dockable, "libera");
            DefaultMutableTreeNode serverNode = nodeField(serverNodes, "serverNode");
            DefaultMutableTreeNode pmNode = nodeField(serverNodes, "pmNode");
            DefaultMutableTreeNode otherNode = nodeField(serverNodes, "otherNode");
            DefaultMutableTreeNode notificationsNode =
                leafNode(dockable, TargetRef.notifications("libera"));
            DefaultMutableTreeNode channelListNode =
                leafNode(dockable, TargetRef.channelList("libera"));
            DefaultTreeModel model = model(dockable);

            moveToServerIndex(model, serverNode, pmNode, 0);
            moveToServerIndex(model, serverNode, channelListNode, 1);
            moveToServerIndex(model, serverNode, otherNode, 2);
            moveToServerIndex(model, serverNode, notificationsNode, 3);

            invokePersistRootSiblingOrderFromTree(dockable, "libera");

            ServerTreeRootSiblingOrder persisted =
                runtime.readServerTreeRootSiblingOrderByServer().get("libera");
            assertNotNull(persisted);
            assertEquals(
                List.of(
                    ServerTreeRootSiblingNode.PRIVATE_MESSAGES,
                    ServerTreeRootSiblingNode.CHANNEL_LIST,
                    ServerTreeRootSiblingNode.OTHER,
                    ServerTreeRootSiblingNode.NOTIFICATIONS),
                persisted.order());
          } catch (Exception e) {
            throw new RuntimeException(e);
          }
        });
  }

  @Test
  void otherNodeIsCollapsedByDefaultWhenServerIsAdded() throws Exception {
    AtomicReference<ServerTreeDockable> ref = new AtomicReference<>();
    onEdt(
        () -> {
          try {
            ServerTreeDockable dockable = newDockable(null);
            invokeAddServerRoot(dockable, "libera");
            ref.set(dockable);
          } catch (Exception e) {
            throw new RuntimeException(e);
          }
        });
    onEdt(() -> {});
    onEdt(
        () -> {
          try {
            ServerTreeDockable dockable = ref.get();
            Object serverNodes = serverNodes(dockable, "libera");
            DefaultMutableTreeNode serverNode = nodeField(serverNodes, "serverNode");
            DefaultMutableTreeNode otherNode = nodeField(serverNodes, "otherNode");
            JTree tree = tree(dockable);

            assertFalse(tree.isExpanded(new TreePath(otherNode.getPath())));
            assertTrue(tree.isExpanded(new TreePath(serverNode.getPath())));
          } catch (Exception e) {
            throw new RuntimeException(e);
          }
        });
  }

  private static ServerTreeDockable newDockable(RuntimeConfigStore runtimeConfig) {
    RuntimeConfigStore effectiveRuntimeConfig =
        runtimeConfig != null ? runtimeConfig : RuntimeConfigStoreTestFixtures.inMemoryStore();
    return ServerTreeDockableTestSupport.newDockable(
        null,
        new RuntimeConfigServerTreeAdapter(effectiveRuntimeConfig),
        null,
        null,
        null,
        new ConnectButton(),
        new DisconnectButton(),
        null,
        null,
        null,
        null);
  }

  private static IrcProperties.Server server(String id) {
    return IrcPropertiesTestFixtures.server(id);
  }

  private static void invokeAddServerRoot(ServerTreeDockable dockable, String serverId)
      throws Exception {
    Method m = ServerTreeDockable.class.getDeclaredMethod("addServerRoot", String.class);
    m.setAccessible(true);
    m.invoke(dockable, serverId);
  }

  private static void invokePersistBuiltInLayoutFromTree(
      ServerTreeDockable dockable, String serverId) throws Exception {
    builtInNodes(dockable).rememberLayoutFromTree(serverId);
  }

  private static void invokePersistRootSiblingOrderFromTree(
      ServerTreeDockable dockable, String serverId) throws Exception {
    builtInNodes(dockable).rememberRootSiblingOrderFromTree(serverId);
  }

  private static ServerTreeBuiltInNodes builtInNodes(ServerTreeDockable dockable) throws Exception {
    Field f = ServerTreeDockable.class.getDeclaredField("builtInNodes");
    f.setAccessible(true);
    return (ServerTreeBuiltInNodes) f.get(dockable);
  }

  @SuppressWarnings("unchecked")
  private static Object serverNodes(ServerTreeDockable dockable, String serverId) throws Exception {
    Field f = ServerTreeDockable.class.getDeclaredField("servers");
    f.setAccessible(true);
    Map<String, Object> servers = (Map<String, Object>) f.get(dockable);
    return servers.get(serverId);
  }

  private static DefaultMutableTreeNode nodeField(Object holder, String field) throws Exception {
    Field f = holder.getClass().getDeclaredField(field);
    f.setAccessible(true);
    return (DefaultMutableTreeNode) f.get(holder);
  }

  @SuppressWarnings("unchecked")
  private static DefaultMutableTreeNode leafNode(ServerTreeDockable dockable, TargetRef ref)
      throws Exception {
    Field f = ServerTreeDockable.class.getDeclaredField("leaves");
    f.setAccessible(true);
    Map<TargetRef, DefaultMutableTreeNode> leaves =
        (Map<TargetRef, DefaultMutableTreeNode>) f.get(dockable);
    return leaves.get(ref);
  }

  private static DefaultTreeModel model(ServerTreeDockable dockable) throws Exception {
    Field f = ServerTreeDockable.class.getDeclaredField("model");
    f.setAccessible(true);
    return (DefaultTreeModel) f.get(dockable);
  }

  private static JTree tree(ServerTreeDockable dockable) throws Exception {
    Field f = ServerTreeDockable.class.getDeclaredField("tree");
    f.setAccessible(true);
    return (JTree) f.get(dockable);
  }

  private static void moveToServerIndex(
      DefaultTreeModel model,
      DefaultMutableTreeNode serverNode,
      DefaultMutableTreeNode node,
      int index) {
    model.removeNodeFromParent(node);
    int clamped = Math.max(0, Math.min(index, serverNode.getChildCount()));
    model.insertNodeInto(node, serverNode, clamped);
  }

  private static void onEdt(Runnable r) throws InvocationTargetException, InterruptedException {
    if (SwingUtilities.isEventDispatchThread()) {
      r.run();
      return;
    }
    SwingUtilities.invokeAndWait(r);
  }
}

package cafe.woden.ircclient.ui.servertree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.config.IrcPropertiesTestFixtures;
import cafe.woden.ircclient.config.api.ServerEntry;
import cafe.woden.ircclient.config.servers.ServerCatalog;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.controls.ConnectButton;
import cafe.woden.ircclient.ui.controls.DisconnectButton;
import io.reactivex.rxjava3.processors.PublishProcessor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import org.junit.jupiter.api.Test;

class ServerTreeDockableIgnoresNodeTest {

  @Test
  void serverRootIncludesIgnoresLeafAfterFilters() throws Exception {
    onEdt(() -> {
      try {
        ServerTreeDockable dockable = newDockable(null);
        invokeAddServerRoot(dockable, "libera");

        TargetRef filtersRef = TargetRef.weechatFilters("libera");
        TargetRef ignoresRef = TargetRef.ignores("libera");

        DefaultMutableTreeNode filtersNode = findLeafNode(dockable, filtersRef);
        DefaultMutableTreeNode ignoresNode = findLeafNode(dockable, ignoresRef);

        assertNotNull(filtersNode);
        assertNotNull(ignoresNode);
        assertEquals(filtersNode.getParent(), ignoresNode.getParent());

        DefaultMutableTreeNode parent = (DefaultMutableTreeNode) ignoresNode.getParent();
        int filtersIdx = parent.getIndex(filtersNode);
        int ignoresIdx = parent.getIndex(ignoresNode);
        assertEquals(filtersIdx + 1, ignoresIdx);
      } catch (Exception e) {
        throw new RuntimeException(e);
      }
    });
  }

  @Test
  void removingServerWhileIgnoresIsSelectedFallsBackToRemainingServerStatus() throws Exception {
    PublishProcessor<List<ServerEntry>> updates = PublishProcessor.create();
    ServerCatalog catalog = mock(ServerCatalog.class);
    when(catalog.entries()).thenReturn(List.of(serverEntry("libera"), serverEntry("oftc")));
    when(catalog.updates()).thenReturn(updates.onBackpressureBuffer());
    AtomicReference<ServerTreeDockable> dockableRef = new AtomicReference<>();

    onEdt(() -> dockableRef.set(newDockable(catalog)));
    onEdt(() -> {
      try {
        ServerTreeDockable dockable = dockableRef.get();
        TargetRef selectedIgnores = TargetRef.ignores("libera");
        dockable.selectTarget(selectedIgnores);
        assertEquals(selectedIgnores, selectedTargetRef(dockable));
      } catch (Exception e) {
        throw new RuntimeException(e);
      }
    });

    updates.onNext(List.of(serverEntry("oftc")));
    // The tree handles the list on the EDT, then selects something else in a later event.
    onEdt(() -> {});
    onEdt(() -> {
      try {
        TargetRef selected = selectedTargetRef(dockableRef.get());
        assertEquals(new TargetRef("oftc", "status"), selected);
      } catch (Exception e) {
        throw new RuntimeException(e);
      }
    });
  }

  private static ServerTreeDockable newDockable(ServerCatalog catalog) {
    return ServerTreeDockableTestSupport.newDockable(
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
  }

  private static void invokeAddServerRoot(ServerTreeDockable dockable, String serverId)
      throws Exception {
    Method m = ServerTreeDockable.class.getDeclaredMethod("addServerRoot", String.class);
    m.setAccessible(true);
    m.invoke(dockable, serverId);
  }

  private static TargetRef selectedTargetRef(ServerTreeDockable dockable) throws Exception {
    Method m = ServerTreeDockable.class.getDeclaredMethod("selectedTargetRef");
    m.setAccessible(true);
    return (TargetRef) m.invoke(dockable);
  }

  private static ServerEntry serverEntry(String id) {
    return ServerEntry.persistent(IrcPropertiesTestFixtures.server(id));
  }

  @SuppressWarnings("unchecked")
  private static DefaultMutableTreeNode findLeafNode(ServerTreeDockable dockable, TargetRef ref)
      throws Exception {
    Field leavesField = ServerTreeDockable.class.getDeclaredField("leaves");
    leavesField.setAccessible(true);
    Map<TargetRef, DefaultMutableTreeNode> leaves =
        (Map<TargetRef, DefaultMutableTreeNode>) leavesField.get(dockable);
    return leaves.get(ref);
  }

  private static void onEdt(Runnable r) throws InvocationTargetException, InterruptedException {
    if (SwingUtilities.isEventDispatchThread()) {
      r.run();
      return;
    }
    SwingUtilities.invokeAndWait(r);
  }
}

package cafe.woden.ircclient.ui.servertree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.config.IrcPropertiesTestFixtures;
import cafe.woden.ircclient.config.api.ServerEntry;
import cafe.woden.ircclient.config.servers.ServerCatalog;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.notifications.internal.NotificationStore;
import cafe.woden.ircclient.ui.controls.ConnectButton;
import cafe.woden.ircclient.ui.controls.DisconnectButton;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeData;
import io.reactivex.rxjava3.processors.PublishProcessor;
import java.awt.Component;
import java.awt.Container;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Shows how many notifications each server has in a real tree. */
class ServerTreeDockableNotificationsTest {

  private static final TargetRef CATS = new TargetRef("libera", "#cats");
  private static final TargetRef DOGS = new TargetRef("oftc", "#dogs");

  private final PublishProcessor<List<ServerEntry>> catalogUpdates = PublishProcessor.create();
  private final NotificationStore notifications = new NotificationStore();
  private ServerTreeDockable dockable;

  @AfterEach
  void closeTree() throws Exception {
    SwingUtilities.invokeAndWait(dockable::shutdown);
  }

  @Test
  void countsNotificationsOfEachServerAsTheyChange() throws Exception {
    openTree("libera", "oftc");
    assertEquals(0, shownCount("libera"));

    notifications.recordHighlight(CATS, "alice");
    notifications.recordHighlight(CATS, "bob");
    notifications.recordHighlight(DOGS, "carol");
    waitForTree();
    assertEquals(2, shownCount("libera"));
    assertEquals(1, shownCount("oftc"));

    notifications.clearServer("libera");
    waitForTree();
    assertEquals(0, shownCount("libera"));
    assertEquals(1, shownCount("oftc"));
  }

  @Test
  void countsEarlierNotificationsWhenAServerIsAdded() throws Exception {
    notifications.recordHighlight(CATS, "alice");
    openTree("libera");
    assertEquals(1, shownCount("libera"));

    notifications.recordHighlight(DOGS, "carol");
    waitForTree();
    catalogUpdates.onNext(entries("libera", "oftc"));
    waitForTree();
    assertEquals(1, shownCount("oftc"));
  }

  private void openTree(String... serverIds) throws Exception {
    ServerCatalog catalog = mock(ServerCatalog.class);
    when(catalog.entries()).thenReturn(entries(serverIds));
    when(catalog.updates()).thenReturn(catalogUpdates);
    SwingUtilities.invokeAndWait(() ->
        dockable =
            ServerTreeDockableTestSupport.newDockable(
                catalog,
                null,
                null,
                null,
                null,
                new ConnectButton(),
                new DisconnectButton(),
                notifications,
                null,
                null,
                null));
    waitForTree();
  }

  private static List<ServerEntry> entries(String... serverIds) {
    return Arrays.stream(serverIds)
        .map(id -> ServerEntry.persistent(IrcPropertiesTestFixtures.server(id)))
        .toList();
  }

  private static void waitForTree() throws Exception {
    SwingUtilities.invokeAndWait(() -> {});
    SwingUtilities.invokeAndWait(() -> {});
  }

  private int shownCount(String serverId) throws Exception {
    TargetRef ref = TargetRef.notifications(serverId);
    AtomicInteger count = new AtomicInteger();
    SwingUtilities.invokeAndWait(() -> {
      DefaultMutableTreeNode root = (DefaultMutableTreeNode) tree(dockable).getModel().getRoot();
      count.set(
          Collections.list(root.preorderEnumeration()).stream()
              .map(node -> ((DefaultMutableTreeNode) node).getUserObject())
              .filter(ServerTreeNodeData.class::isInstance)
              .map(ServerTreeNodeData.class::cast)
              .filter(data -> ref.equals(data.ref))
              .findFirst()
              .orElseThrow()
              .highlightUnread);
    });
    return count.get();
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
}

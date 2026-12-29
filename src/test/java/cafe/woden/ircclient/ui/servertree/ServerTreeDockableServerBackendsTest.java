package cafe.woden.ircclient.ui.servertree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.AvailableBackendIdsPort;
import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.config.IrcPropertiesTestFixtures;
import cafe.woden.ircclient.config.api.ServerEntry;
import cafe.woden.ircclient.config.servers.ServerCatalog;
import cafe.woden.ircclient.irc.backend.IrcBackendModePort;
import cafe.woden.ircclient.ui.backend.BackendUiProfileProvider;
import cafe.woden.ircclient.ui.controls.ConnectButton;
import cafe.woden.ircclient.ui.controls.DisconnectButton;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeQuasselNetworkNodeData;
import cafe.woden.ircclient.ui.servertree.resolver.ServerTreeQuasselNetworkParentResolver.NetworkPresentation;
import io.reactivex.rxjava3.core.Flowable;
import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Checks in a real tree that servers are treated according to their backend. */
class ServerTreeDockableServerBackendsTest {

  private static final List<NetworkPresentation> NETWORKS =
      List.of(new NetworkPresentation("libera", "Libera", true, true));

  private ServerTreeDockable dockable;

  @AfterEach
  void closeTree() throws Exception {
    onEdt(
        () -> {
          dockable.shutdown();
          return null;
        });
  }

  @Test
  void asksTheBackendProfilesFirst() throws Exception {
    IrcBackendModePort backendMode = mock(IrcBackendModePort.class);
    when(backendMode.backendIdForServer(any())).thenReturn("irc");
    when(backendMode.backendIdForServer("core")).thenReturn("quassel-core");
    // The catalog disagrees, to show which of the two is used.
    openTree(
        new BackendUiProfileProvider(backendMode, AvailableBackendIdsPort.builtInsOnly()),
        server("core", IrcProperties.Server.Backend.IRC),
        server("libera", IrcProperties.Server.Backend.QUASSEL_CORE));

    syncNetworks();

    assertEquals(List.of("core"), serversWithNetworks());
    assertTrue(tooltip(serverNode("core")).contains("Backend: Quassel Core."));
    assertTrue(tooltip(serverNode("libera")).contains("Backend: IRC."));
  }

  @Test
  void fallsBackToTheCatalogWithoutBackendProfiles() throws Exception {
    openTree(
        null,
        server("core", IrcProperties.Server.Backend.QUASSEL_CORE),
        server("libera", IrcProperties.Server.Backend.IRC));

    syncNetworks();

    assertEquals(List.of("core"), serversWithNetworks());
    assertFalse(tooltip(serverNode("core")).contains("Backend:"));
  }

  @Test
  void survivesHavingNeitherProfilesNorCatalogEntry() throws Exception {
    ServerCatalog catalog = catalog(server("core", IrcProperties.Server.Backend.QUASSEL_CORE));
    when(catalog.findEntry(any())).thenReturn(Optional.empty());
    openTree(null, catalog);

    syncNetworks();

    assertEquals(List.of(), serversWithNetworks());
  }

  private static ServerEntry server(String id, IrcProperties.Server.Backend backend) {
    return ServerEntry.persistent(
        IrcPropertiesTestFixtures.serverBuilder(id).backend(backend).build());
  }

  private static ServerCatalog catalog(ServerEntry... entries) {
    ServerCatalog catalog = mock(ServerCatalog.class);
    when(catalog.entries()).thenReturn(List.of(entries));
    when(catalog.updates()).thenReturn(Flowable.never());
    for (ServerEntry entry : entries) {
      when(catalog.findEntry(entry.server().id())).thenReturn(Optional.of(entry));
    }
    return catalog;
  }

  private void openTree(BackendUiProfileProvider profiles, ServerEntry... entries)
      throws Exception {
    openTree(profiles, catalog(entries));
  }

  private void openTree(BackendUiProfileProvider profiles, ServerCatalog catalog) throws Exception {
    dockable =
        onEdt(
            () ->
                ServerTreeDockableTestSupport.newDockable(
                    catalog,
                    null,
                    null,
                    null,
                    null,
                    null,
                    new ConnectButton(),
                    new DisconnectButton(),
                    null,
                    null,
                    null,
                    null,
                    profiles));
    onEdt(() -> null);
  }

  private void syncNetworks() throws Exception {
    onEdt(
        () -> {
          dockable.syncQuasselNetworks("core", NETWORKS);
          dockable.syncQuasselNetworks("libera", NETWORKS);
          return null;
        });
  }

  private List<String> serversWithNetworks() throws Exception {
    return nodes().stream()
        .map(DefaultMutableTreeNode::getUserObject)
        .filter(ServerTreeQuasselNetworkNodeData.class::isInstance)
        .map(ServerTreeQuasselNetworkNodeData.class::cast)
        .filter(network -> !network.emptyState())
        .map(ServerTreeQuasselNetworkNodeData::serverId)
        .toList();
  }

  private DefaultMutableTreeNode serverNode(String serverId) throws Exception {
    return nodes().stream()
        .filter(node -> serverId.equals(node.getUserObject()))
        .findFirst()
        .orElseThrow();
  }

  private String tooltip(DefaultMutableTreeNode node) throws Exception {
    return onEdt(
        () -> {
          JTree tree = tree(dockable);
          TreePath path = new TreePath(node.getPath());
          tree.makeVisible(path);
          tree.setSize(tree.getPreferredSize());
          Rectangle row = tree.getPathBounds(path);
          return tree.getToolTipText(
              new MouseEvent(
                  tree, MouseEvent.MOUSE_MOVED, 0, 0, row.x + 2, row.y + row.height / 2, 0, false));
        });
  }

  private List<DefaultMutableTreeNode> nodes() throws Exception {
    return onEdt(
        () -> {
          DefaultMutableTreeNode root =
              (DefaultMutableTreeNode) tree(dockable).getModel().getRoot();
          return Collections.list(root.preorderEnumeration()).stream()
              .map(DefaultMutableTreeNode.class::cast)
              .toList();
        });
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

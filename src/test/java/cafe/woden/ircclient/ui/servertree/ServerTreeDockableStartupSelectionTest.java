package cafe.woden.ircclient.ui.servertree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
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
import io.reactivex.rxjava3.processors.PublishProcessor;
import java.awt.Component;
import java.awt.Container;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.stream.Stream;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.TreePath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Checks in a real tree what is selected after startup. */
class ServerTreeDockableStartupSelectionTest {

  private static final TargetRef CHANNEL = new TargetRef("oftc", "#java");

  @TempDir Path tempDir;
  private final PublishProcessor<List<ServerEntry>> catalogUpdates = PublishProcessor.create();
  private RuntimeConfigStore config;
  private ServerTreeDockable dockable;

  @BeforeEach
  void createConfig() {
    config = RuntimeConfigStoreTestFixtures.store(tempDir.resolve("ircafe.yml"));
  }

  @AfterEach
  void closeTree() throws Exception {
    onEdt(() -> {
      dockable.shutdown();
      return null;
    });
  }

  @Test
  void selectsTheChannelListWithoutARememberedSelection() throws Exception {
    openTreeAndAddServers("libera");

    assertEquals(TargetRef.channelList("libera"), selected());
  }

  @Test
  void startsOnTheRememberedServerUntilTheRememberedChannelIsOpened() throws Exception {
    config.rememberLastSelectedTarget(CHANNEL.serverId(), CHANNEL.target());

    openTreeAndAddServers("libera", "oftc", "undernet");
    assertEquals(TargetRef.channelList("oftc"), selected());

    open(new TargetRef("oftc", "#other"));
    assertEquals(TargetRef.channelList("oftc"), selected());
    open(CHANNEL);
    assertEquals(CHANNEL, selected());
  }

  @Test
  void selectsTheRememberedChannelOnlyOnce() throws Exception {
    config.rememberLastSelectedTarget(CHANNEL.serverId(), CHANNEL.target());
    openTreeAndAddServers("oftc");
    open(CHANNEL);
    TargetRef status = new TargetRef("oftc", "status");
    onEdt(() -> {
      dockable.removeTarget(CHANNEL);
      dockable.selectTarget(status);
      return null;
    });

    open(CHANNEL);

    assertEquals(status, selected());
  }

  @Test
  void startsOnAnotherServerWhenTheRememberedOneIsGone() throws Exception {
    config.rememberLastSelectedTarget("gone", "#java");

    openTreeAndAddServers("libera");

    assertEquals(TargetRef.channelList("libera"), selected());
  }

  @Test
  void keepsTheSelectionWhenAServerIsAddedLater() throws Exception {
    openTreeAndAddServers("libera");
    TargetRef status = new TargetRef("libera", "status");
    onEdt(() -> {
      dockable.selectTarget(status);
      return null;
    });

    addServers("libera", "oftc");

    assertEquals(status, selected());
  }

  @Test
  void hasNothingToRememberWithoutServers() throws Exception {
    openTreeAndAddServers();

    assertNull(selected());
  }

  @Test
  void remembersTheOpenTargetWhenAServerNameIsSelected() throws Exception {
    openTreeAndAddServers("libera");
    TargetRef status = new TargetRef("libera", "status");

    onEdt(() -> {
      dockable.selectTarget(status);
      JTree tree = findTree(dockable);
      TreePath server = tree.getSelectionPath().getParentPath();
      tree.setSelectionPath(server);
      assertEquals(server, tree.getSelectionPath());
      return null;
    });

    assertEquals(status, selected());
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

  private TargetRef selected() throws Exception {
    return onEdt(dockable::selectedTargetForPersistence);
  }

  private void open(TargetRef ref) throws Exception {
    onEdt(() -> {
      dockable.ensureNode(ref);
      return null;
    });
  }

  private void openTreeAndAddServers(String... serverIds) throws Exception {
    ServerCatalog catalog = mock(ServerCatalog.class);
    when(catalog.entries()).thenReturn(List.of());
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
                null,
                null,
                null));
    onEdt(() -> null);
    addServers(serverIds);
  }

  private void addServers(String... serverIds) throws Exception {
    catalogUpdates.onNext(
        Stream.of(serverIds)
            .map(id -> ServerEntry.persistent(IrcPropertiesTestFixtures.server(id)))
            .toList());
    onEdt(() -> null);
    onEdt(() -> null);
  }

  private static <T> T onEdt(Callable<T> action) throws Exception {
    FutureTask<T> task = new FutureTask<>(action);
    SwingUtilities.invokeLater(task);
    return task.get();
  }
}

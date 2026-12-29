package cafe.woden.ircclient.ui.servertree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.config.IrcPropertiesTestFixtures;
import cafe.woden.ircclient.config.RuntimeConfigStoreTestFixtures;
import cafe.woden.ircclient.config.adapter.RuntimeConfigServerTreeAdapter;
import cafe.woden.ircclient.config.api.ServerEntry;
import cafe.woden.ircclient.config.api.ServerTreeBuiltInVisibilityConfigPort.ServerTreeBuiltInNodesVisibility;
import cafe.woden.ircclient.config.runtime.RuntimeConfigStore;
import cafe.woden.ircclient.config.servers.ServerCatalog;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.controls.ConnectButton;
import cafe.woden.ircclient.ui.controls.DisconnectButton;
import io.reactivex.rxjava3.processors.PublishProcessor;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.stream.Stream;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Checks in a real tree that a group selected in the last session is selected again. */
class ServerTreeDockableRememberedGroupTest {

  private static final TargetRef MONITOR = TargetRef.monitorGroup("oftc");
  private static final TargetRef INTERCEPTORS = TargetRef.interceptorsGroup("oftc");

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
    onEdt(
        () -> {
          dockable.shutdown();
          return null;
        });
  }

  static Stream<TargetRef> groups() {
    return Stream.of(MONITOR, INTERCEPTORS);
  }

  @ParameterizedTest
  @MethodSource("groups")
  void selectsTheRememberedGroupOnceItsServerIsAdded(TargetRef group) throws Exception {
    config.rememberLastSelectedTarget(group.serverId(), group.target());

    openTreeAndAddServers();

    assertEquals(group, onEdt(dockable::selectedTargetForPersistence));
  }

  @Test
  void leavesAHiddenGroupUnselected() throws Exception {
    config.rememberServerTreeBuiltInNodesVisibility(
        "oftc", new ServerTreeBuiltInNodesVisibility(true, true, true, false, true));
    config.rememberLastSelectedTarget(MONITOR.serverId(), MONITOR.target());

    openTreeAndAddServers();

    assertNotEquals(MONITOR, onEdt(dockable::selectedTargetForPersistence));
  }

  private void openTreeAndAddServers() throws Exception {
    ServerCatalog catalog = mock(ServerCatalog.class);
    when(catalog.entries()).thenReturn(List.of());
    when(catalog.updates()).thenReturn(catalogUpdates);
    dockable =
        onEdt(
            () ->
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
    catalogUpdates.onNext(
        Stream.of("libera", "oftc")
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

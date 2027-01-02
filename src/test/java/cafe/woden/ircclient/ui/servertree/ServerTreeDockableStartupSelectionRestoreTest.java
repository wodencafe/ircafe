package cafe.woden.ircclient.ui.servertree;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.subscribers.TestSubscriber;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.List;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServerTreeDockableStartupSelectionRestoreTest {

  @TempDir Path tempDir;

  @Test
  void startupPrefersRememberedTargetWhenLeafExists() throws Exception {
    RuntimeConfigStore store = RuntimeConfigStoreTestFixtures.store(tempDir.resolve("ircafe.yml"));
    store.rememberLastSelectedTarget("libera", "status");

    ServerTreeDockable dockable = newDockable(store);

    onEdt(() -> {});

    assertEquals(new TargetRef("libera", "status"), selectedTargetRef(dockable));
  }

  @Test
  void startupFallsBackToDefaultWhenRememberedTargetDoesNotExist() throws Exception {
    RuntimeConfigStore store = RuntimeConfigStoreTestFixtures.store(tempDir.resolve("ircafe.yml"));
    store.rememberLastSelectedTarget("libera", "#does-not-exist");

    ServerTreeDockable dockable = newDockable(store);

    onEdt(() -> {});

    assertEquals(TargetRef.channelList("libera"), selectedTargetRef(dockable));
  }

  @Test
  void startupRestoresRememberedTargetWhenItBecomesSelectableLater() throws Exception {
    RuntimeConfigStore store = RuntimeConfigStoreTestFixtures.store(tempDir.resolve("ircafe.yml"));
    TargetRef remembered = new TargetRef("libera", "##Llamas");
    store.rememberLastSelectedTarget(remembered.serverId(), remembered.target());

    ServerTreeDockable dockable = newDockable(store);

    onEdt(() -> {});
    assertEquals(TargetRef.channelList("libera"), selectedTargetRef(dockable));

    onEdt(() -> dockable.ensureNode(remembered));
    onEdt(() -> {});

    assertEquals(remembered, selectedTargetRef(dockable));
  }

  @Test
  void lateSubscriberReceivesRestoredSelectionFromReplay() throws Exception {
    RuntimeConfigStore store = RuntimeConfigStoreTestFixtures.store(tempDir.resolve("ircafe.yml"));
    TargetRef remembered = new TargetRef("libera", "##Llamas");
    store.rememberLastSelectedTarget(remembered.serverId(), remembered.target());

    ServerTreeDockable dockable = newDockable(store);

    onEdt(() -> dockable.ensureNode(remembered));
    onEdt(() -> {});

    TestSubscriber<TargetRef> subscriber = dockable.selectionStream().test();
    subscriber.awaitCount(1);
    subscriber.assertValue(remembered);
  }

  private static ServerTreeDockable newDockable(RuntimeConfigStore runtimeConfigStore) {
    ServerCatalog catalog = mock(ServerCatalog.class);
    when(catalog.entries()).thenReturn(List.of(serverEntry("libera")));
    when(catalog.updates()).thenReturn(Flowable.never());
    when(catalog.containsId("libera")).thenReturn(true);
    return ServerTreeDockableTestSupport.newDockable(
        catalog,
        new RuntimeConfigServerTreeAdapter(runtimeConfigStore),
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

  private static TargetRef selectedTargetRef(ServerTreeDockable dockable) throws Exception {
    Method m = ServerTreeDockable.class.getDeclaredMethod("selectedTargetRef");
    m.setAccessible(true);
    return (TargetRef) m.invoke(dockable);
  }

  private static ServerEntry serverEntry(String id) {
    return ServerEntry.persistent(IrcPropertiesTestFixtures.server(id));
  }

  private static void onEdt(Runnable r) throws InvocationTargetException, InterruptedException {
    if (SwingUtilities.isEventDispatchThread()) {
      r.run();
      return;
    }
    SwingUtilities.invokeAndWait(r);
  }
}

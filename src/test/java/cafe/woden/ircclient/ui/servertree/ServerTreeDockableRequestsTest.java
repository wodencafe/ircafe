package cafe.woden.ircclient.ui.servertree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.ConnectionState;
import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.config.IrcPropertiesTestFixtures;
import cafe.woden.ircclient.config.api.ServerEntry;
import cafe.woden.ircclient.config.servers.ServerCatalog;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.controls.ConnectButton;
import cafe.woden.ircclient.ui.controls.DisconnectButton;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeData;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import java.awt.Component;
import java.awt.Container;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Uses the menus of a real tree and checks that each action reaches only its own listeners. */
class ServerTreeDockableRequestsTest {

  private static final ServerEntry CORE =
      ServerEntry.persistent(
          IrcPropertiesTestFixtures.serverBuilder("core")
              .backend(IrcProperties.Server.Backend.QUASSEL_CORE)
              .build());
  private static final TargetRef JAVA = new TargetRef("core", "#java");
  private static final TargetRef ALICE = new TargetRef("core", "alice");

  private final CompositeDisposable subscriptions = new CompositeDisposable();
  private final List<String> requests = new CopyOnWriteArrayList<>();
  private ServerTreeDockable dockable;

  @BeforeEach
  void openTree() throws Exception {
    ServerCatalog catalog = mock(ServerCatalog.class);
    when(catalog.entries()).thenReturn(List.of(CORE));
    when(catalog.updates()).thenReturn(Flowable.never());
    when(catalog.findEntry(any())).thenReturn(Optional.of(CORE));
    run(() ->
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
                null));
    run(() -> {
      dockable.ensureNode(JAVA);
      dockable.ensureNode(ALICE);
    });
    record("connect", dockable.connectServerRequests());
    record("disconnect", dockable.disconnectServerRequests());
    record("close target", dockable.closeTargetRequests());
    record("join", dockable.joinChannelRequests());
    record("part", dockable.disconnectChannelRequests());
    record("bouncer detach", dockable.bouncerDetachChannelRequests());
    record("close channel", dockable.closeChannelRequests());
    record("channels changed", dockable.managedChannelsChangedByServer());
    record("clear log", dockable.clearLogRequests());
    record("open dock", dockable.openPinnedChatRequests());
    record("quassel setup", dockable.quasselSetupRequests());
    record("quassel networks", dockable.quasselNetworkManagerRequests());
    record("mode details", dockable.channelModeDetailsRequests());
    record("mode refresh", dockable.channelModeRefreshRequests());
    record("mode set", dockable.channelModeSetRequests());
    record("capability", dockable.ircv3CapabilityToggleRequests());
  }

  @AfterEach
  void closeTree() throws Exception {
    subscriptions.dispose();
    run(() -> dockable.shutdown());
  }

  @Test
  void sendsServerRequests() throws Exception {
    choose("core", "Connect \"core\"");
    assertRequested("connect core");

    run(() -> dockable.setServerConnectionState("core", ConnectionState.CONNECTED));
    choose("core", "Disconnect \"core\"");
    assertRequested("disconnect core");

    choose("core", "Manage Quassel Networks...");
    assertRequested("quassel networks core");

    run(() -> dockable.setServerConnectionDiagnostics("core", "Setup required", null));
    choose("core", "Complete Quassel Setup...");
    assertRequested("quassel setup core");
  }

  @Test
  void sendsChannelRequests() throws Exception {
    choose(JAVA, "Open chat dock");
    assertRequested("open dock " + JAVA);
    choose(JAVA, "Clear Log…");
    assertRequested("clear log " + JAVA);
    choose(JAVA, "Channel Details...");
    assertRequested("mode details " + JAVA);
    choose(JAVA, "Refresh Modes");
    assertRequested("mode refresh " + JAVA);
    choose(JAVA, "Pin Channel");
    assertRequested("channels changed core");
    choose(JAVA, "Disconnect \"#java\"");
    assertRequested("part " + JAVA);
    choose(JAVA, "Close and PART \"#java\"");
    assertRequested("close channel " + JAVA);
  }

  @Test
  void sendsRequestsForADisconnectedChannel() throws Exception {
    run(() -> dockable.setChannelDisconnected(JAVA, true));
    requests.clear();

    choose(JAVA, "Reconnect \"#java\"");
    assertRequested("join " + JAVA);
    choose(JAVA, "Close Channel \"#java\"");
    assertRequested("close channel " + JAVA);
  }

  @Test
  void detachesAChannelThroughABouncer() throws Exception {
    run(() -> {
      dockable.setServerConnectionState("core", ConnectionState.CONNECTED);
      dockable.setServerIrcv3Capability("core", "znc.in/playback", "ACK", true);
    });

    choose(JAVA, "Detach (Bouncer) \"#java\"");
    assertRequested("bouncer detach " + JAVA);
  }

  @Test
  void closesAPrivateChat() throws Exception {
    choose(ALICE, "Close \"alice\"");
    assertRequested("close target " + ALICE);
  }

  private void record(String name, Flowable<?> stream) {
    subscriptions.add(stream.subscribe(value -> requests.add(name + " " + value)));
  }

  private void assertRequested(String request) {
    assertEquals(List.of(request), requests);
    requests.clear();
  }

  private void choose(TargetRef ref, String text) throws Exception {
    choose(value -> value instanceof ServerTreeNodeData data && ref.equals(data.ref), text);
  }

  private void choose(String serverId, String text) throws Exception {
    choose(serverId::equals, text);
  }

  private void choose(Predicate<Object> value, String text) throws Exception {
    onEdt(() -> {
      DefaultMutableTreeNode root = (DefaultMutableTreeNode) tree(dockable).getModel().getRoot();
      DefaultMutableTreeNode node =
          Collections.list(root.preorderEnumeration()).stream()
              .map(DefaultMutableTreeNode.class::cast)
              .filter(candidate -> value.test(candidate.getUserObject()))
              .findFirst()
              .orElseThrow();
      item(menu(new TreePath(node.getPath())), text).doClick();
      return null;
    });
  }

  private static JMenuItem item(Container menu, String text) {
    JMenuItem item = find(menu, text);
    if (item == null) throw new AssertionError("No menu item named " + text);
    return item;
  }

  private static JMenuItem find(Container menu, String text) {
    for (Component child : menu.getComponents()) {
      if (child instanceof JMenuItem item && text.equals(item.getText())) return item;
      if (child instanceof JMenu submenu) {
        JMenuItem item = find(submenu.getPopupMenu(), text);
        if (item != null) return item;
      }
    }
    return null;
  }

  @SuppressWarnings("unchecked")
  private JPopupMenu menu(TreePath path) throws ReflectiveOperationException {
    Field builder = ServerTreeDockable.class.getDeclaredField("contextMenuBuilder");
    builder.setAccessible(true);
    return ((Function<TreePath, JPopupMenu>) builder.get(dockable)).apply(path);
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

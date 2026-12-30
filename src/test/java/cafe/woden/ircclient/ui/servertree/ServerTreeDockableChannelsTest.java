package cafe.woden.ircclient.ui.servertree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.controls.ConnectButton;
import cafe.woden.ircclient.ui.controls.DisconnectButton;
import cafe.woden.ircclient.ui.servertree.ServerTreeDockable.ChannelSortMode;
import cafe.woden.ircclient.ui.servertree.ServerTreeDockable.ManagedChannelEntry;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeData;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import java.awt.Component;
import java.awt.Container;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Orders, changes and requests channels in a real tree. */
class ServerTreeDockableChannelsTest {

  private static final TargetRef BIRD = new TargetRef("libera", "#bird");
  private static final TargetRef CAT = new TargetRef("libera", "#cat");
  private static final TargetRef ANT = new TargetRef("libera", "#ant");
  private static final TargetRef ALICE = new TargetRef("libera", "alice");

  private final CompositeDisposable subscriptions = new CompositeDisposable();
  private ServerTreeDockable dockable;

  @BeforeEach
  void openTree() throws Exception {
    run(() -> {
      dockable =
          ServerTreeDockableTestSupport.newDockable(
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
              null);
      dockable.ensureNode(BIRD);
      dockable.ensureNode(CAT);
      dockable.ensureNode(ANT);
      dockable.ensureNode(ALICE);
      dockable.ensureNode(new TargetRef("oftc", "#other"));
    });
  }

  @AfterEach
  void closeTree() throws Exception {
    subscriptions.dispose();
    run(() -> dockable.shutdown());
  }

  @Test
  void sortsChannelsByTheChosenMode() throws Exception {
    assertEquals(ChannelSortMode.CUSTOM, dockable.channelSortModeForServer("libera"));
    assertEquals(List.of("#bird", "#cat", "#ant"), shown());

    sortBy(ChannelSortMode.ALPHABETICAL);
    assertEquals(List.of("#ant", "#bird", "#cat"), shown());

    run(() -> {
      dockable.markUnread(CAT);
      dockable.markUnread(CAT);
      dockable.markHighlight(BIRD);
      dockable.markUnread(ANT);
    });
    sortBy(ChannelSortMode.MOST_UNREAD_MESSAGES);
    assertEquals(List.of("#cat", "#ant", "#bird"), shown());

    sortBy(ChannelSortMode.MOST_UNREAD_NOTIFICATIONS);
    assertEquals(List.of("#bird", "#ant", "#cat"), shown());

    sortBy(ChannelSortMode.MOST_RECENT_ACTIVITY);
    assertEquals(List.of("#ant", "#bird", "#cat"), shown());
    run(() -> dockable.markUnread(CAT));
    assertEquals(List.of("#cat", "#ant", "#bird"), shown());

    dockable.setChannelSortModeForServer("libera", null);
    assertEquals(ChannelSortMode.CUSTOM, dockable.channelSortModeForServer("libera"));
    assertEquals(ChannelSortMode.CUSTOM, dockable.channelSortModeForServer("oftc"));
  }

  @Test
  void keepsPinnedChannelsAboveTheCustomOrder() throws Exception {
    dockable.setChannelCustomOrderForServer(" libera ", List.of("#cat", "#ant", "#bird"));
    assertEquals(List.of("#cat", "#ant", "#bird"), shown());

    dockable.setChannelPinned(BIRD, true);
    assertEquals(List.of("#bird", "#cat", "#ant"), shown());
    assertTrue(dockable.isChannelPinned(BIRD));
    assertFalse(dockable.isChannelPinned(CAT));
  }

  @Test
  void listsTheChannelsOfOneServer() throws Exception {
    dockable.setChannelAutoReattach(CAT, false);
    run(() -> {
      dockable.setChannelDisconnected(BIRD, true);
      dockable.markUnread(ANT);
      dockable.markHighlight(ANT);
    });

    assertEquals(List.of("#ant", "#bird", "#cat"), dockable.openChannelsForServer("libera"));
    assertEquals(
        List.of(
            new ManagedChannelEntry("#bird", true, true, 0),
            new ManagedChannelEntry("#cat", false, false, 0),
            new ManagedChannelEntry("#ant", false, true, 2)),
        dockable.managedChannelsForServer(" libera "));
    assertEquals(List.of(), dockable.openChannelsForServer(" "));
    assertEquals(List.of(), dockable.managedChannelsForServer(null));
    assertEquals(List.of(), dockable.managedChannelsForServer("unknown"));
  }

  @Test
  void clearsAndStopsCountingMutedChannels() throws Exception {
    run(() -> {
      dockable.markUnread(CAT);
      dockable.setChannelMuted(CAT, true);
      dockable.markUnread(CAT);
      dockable.markHighlight(CAT);
      dockable.markUnread(ANT);
    });
    assertTrue(dockable.isChannelMuted(CAT));
    assertFalse(dockable.isChannelMuted(ANT));
    assertEquals(0, notifications("#cat"));
    assertEquals(1, notifications("#ant"));

    run(() -> {
      dockable.setChannelMuted(CAT, false);
      dockable.markUnread(CAT);
    });
    assertFalse(dockable.isChannelMuted(CAT));
    assertEquals(1, notifications("#cat"));
  }

  @Test
  void announcesWhichServerChanged() throws Exception {
    List<String> changed = new CopyOnWriteArrayList<>();
    subscriptions.add(dockable.managedChannelsChangedByServer().subscribe(changed::add));

    dockable.setChannelMuted(CAT, true);
    dockable.setChannelAutoReattach(CAT, false);
    sortBy(ChannelSortMode.ALPHABETICAL);
    sortBy(ChannelSortMode.ALPHABETICAL);

    assertEquals(List.of("libera", "libera", "libera"), changed);
  }

  @Test
  void keepsTheSelectedChannelWithoutAnnouncingItAgain() throws Exception {
    List<TargetRef> announced = new CopyOnWriteArrayList<>();
    run(() -> dockable.selectTarget(CAT));
    subscriptions.add(dockable.selectionStream().subscribe(announced::add));

    sortBy(ChannelSortMode.MOST_RECENT_ACTIVITY);
    run(() -> dockable.markUnread(ANT));
    assertSelected(CAT, "#ant", "#bird", "#cat");

    dockable.setChannelPinned(BIRD, true);
    assertSelected(CAT, "#bird", "#ant", "#cat");

    sortBy(ChannelSortMode.MOST_UNREAD_MESSAGES);
    run(() -> {
      dockable.markUnread(CAT);
      dockable.markUnread(CAT);
    });
    assertSelected(CAT, "#bird", "#cat", "#ant");

    sortBy(ChannelSortMode.ALPHABETICAL);
    run(() -> dockable.ensureNode(new TargetRef("libera", "#aaa")));
    assertSelected(CAT, "#bird", "#aaa", "#ant", "#cat");

    dockable.setChannelSortModeForServer("libera", ChannelSortMode.CUSTOM);
    dockable.setChannelCustomOrderForServer("libera", List.of("#cat", "#ant", "#aaa", "#bird"));
    assertSelected(CAT, "#bird", "#cat", "#ant", "#aaa");

    assertEquals(List.of(CAT), announced);
    run(() -> dockable.selectTarget(ANT));
    assertEquals(List.of(CAT, ANT), announced);
  }

  @Test
  void requestsChannelsOnly() {
    List<String> requests = new CopyOnWriteArrayList<>();
    subscriptions.addAll(
        dockable.joinChannelRequests().subscribe(ref -> requests.add("join " + ref.target())),
        dockable.disconnectChannelRequests().subscribe(ref -> requests.add("part " + ref.target())),
        dockable.closeChannelRequests().subscribe(ref -> requests.add("close " + ref.target())));

    for (TargetRef ref : new TargetRef[] {CAT, ALICE, null}) {
      dockable.requestJoinChannel(ref);
      dockable.requestDisconnectChannel(ref);
      dockable.requestCloseChannel(ref);
    }

    assertEquals(List.of("join #cat", "part #cat", "close #cat"), requests);
  }

  @Test
  void ignoresSettingsForOtherTargets() {
    dockable.setChannelPinned(ALICE, true);
    dockable.setChannelMuted(ALICE, true);
    dockable.setChannelAutoReattach(ALICE, false);

    assertFalse(dockable.isChannelPinned(ALICE));
    assertFalse(dockable.isChannelMuted(ALICE));
    assertTrue(dockable.isChannelAutoReattach(ALICE));
    assertTrue(dockable.isChannelAutoReattach(null));
  }

  private void sortBy(ChannelSortMode mode) throws Exception {
    dockable.setChannelSortModeForServer("libera", mode);
    assertEquals(mode, dockable.channelSortModeForServer("libera"));
  }

  private void assertSelected(TargetRef selected, String... channels) throws Exception {
    assertEquals(List.of(channels), shown());
    assertEquals(
        selected,
        onEdt(() ->
            tree(dockable).getLastSelectedPathComponent() instanceof DefaultMutableTreeNode node
                ? refOf(node)
                : null));
  }

  private int notifications(String channel) {
    return dockable.managedChannelsForServer("libera").stream()
        .filter(entry -> channel.equals(entry.channel()))
        .findFirst()
        .orElseThrow()
        .notifications();
  }

  /** Returns the channels below the server from top to bottom. */
  private List<String> shown() throws Exception {
    return onEdt(() -> {
      DefaultMutableTreeNode root = (DefaultMutableTreeNode) tree(dockable).getModel().getRoot();
      return Collections.list(root.preorderEnumeration()).stream()
          .map(node -> refOf((DefaultMutableTreeNode) node))
          .filter(Objects::nonNull)
          .filter(ref -> ref.isChannel() && ref.serverId().equals("libera"))
          .map(TargetRef::target)
          .toList();
    });
  }

  private static TargetRef refOf(DefaultMutableTreeNode node) {
    return node.getUserObject() instanceof ServerTreeNodeData data ? data.ref : null;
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

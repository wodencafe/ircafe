package cafe.woden.ircclient.ui.coordinator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.irc.IrcEvent.NickInfo;
import cafe.woden.ircclient.irc.port.IrcMediatorInteractionPort;
import cafe.woden.ircclient.irc.roster.UserListStore;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.state.api.ModeRoutingPort;
import cafe.woden.ircclient.ui.bus.OutboundLineBus;
import cafe.woden.ircclient.ui.channellist.ChannelListActions;
import cafe.woden.ircclient.ui.channellist.ChannelListPanel;
import cafe.woden.ircclient.ui.servertree.ServerTreeDockable;
import cafe.woden.ircclient.ui.userlist.UserListDockable;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import io.reactivex.rxjava3.plugins.RxJavaPlugins;
import io.reactivex.rxjava3.processors.FlowableProcessor;
import io.reactivex.rxjava3.processors.PublishProcessor;
import io.reactivex.rxjava3.schedulers.TestScheduler;
import io.reactivex.rxjava3.subjects.CompletableSubject;
import io.reactivex.rxjava3.subscribers.TestSubscriber;
import java.awt.Component;
import java.awt.Container;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BiPredicate;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.mockito.ArgumentCaptor;

class ChatChannelListCoordinatorTest {

  @Test
  void refreshManagedChannelsCardBuildsRowsFromServerTreeAndUserCounts() {
    ChannelListPanel channelListPanel = mock(ChannelListPanel.class);
    ServerTreeDockable serverTree = mock(ServerTreeDockable.class);
    UserListStore userListStore = mock(UserListStore.class);
    UserListDockable usersDock = mock(UserListDockable.class);

    ChatChannelListCoordinator coordinator =
        new ChatChannelListCoordinator(
            channelListPanel,
            serverTree,
            new OutboundLineBus(),
            userListStore,
            usersDock,
            () -> TargetRef.channelList("libera"),
            sid -> "",
            (sid, channel) -> "",
            ChatChannelListCoordinatorTest::emptyBanListSnapshot);

    when(serverTree.managedChannelsForServer("libera"))
        .thenReturn(List.of(new ServerTreeDockable.ManagedChannelEntry("#ircafe", false, true, 3)));
    when(serverTree.channelSortModeForServer("libera"))
        .thenReturn(ServerTreeDockable.ChannelSortMode.ALPHABETICAL);
    when(userListStore.get("libera", "#ircafe"))
        .thenReturn(List.of(mock(NickInfo.class), mock(NickInfo.class)));

    coordinator.refreshManagedChannelsCard("libera");

    verify(channelListPanel)
        .setManagedChannels(
            eq("libera"),
            argThat(
                rows -> {
                  assertEquals(1, rows.size());
                  ChannelListPanel.ManagedChannelRow row = rows.getFirst();
                  assertEquals("#ircafe", row.channel());
                  assertEquals(false, row.detached());
                  assertEquals(true, row.autoReattach());
                  assertEquals(2, row.users());
                  assertEquals(3, row.notifications());
                  return true;
                }),
            eq(ChannelListPanel.ManagedSortMode.ALPHABETICAL));
  }

  @Test
  void managedChannelsTableFollowsModeChangesAfterTheListLoads() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          ChannelListPanel panel = new ChannelListPanel();
          panel.setServerId("libera");
          ServerTreeDockable serverTree = mock(ServerTreeDockable.class);
          when(serverTree.managedChannelsForServer("libera"))
              .thenReturn(
                  List.of(new ServerTreeDockable.ManagedChannelEntry("#ircafe", false, true, 0)));
          ChatChannelListCoordinator coordinator =
              new ChatChannelListCoordinator(
                  panel,
                  serverTree,
                  new OutboundLineBus(),
                  mock(UserListStore.class),
                  mock(UserListDockable.class),
                  () -> TargetRef.channelList("libera"),
                  sid -> "",
                  (sid, channel) -> "",
                  ChatChannelListCoordinatorTest::emptyBanListSnapshot);

          coordinator.refreshManagedChannelsCard("libera");
          assertEquals("(Unknown)", shownModes(panel));

          panel.setChannelModeSnapshot("libera", "#ircafe", "+nt", "");
          assertEquals("+nt", shownModes(panel));

          coordinator.refreshManagedChannelsCard("libera");
          panel.setChannelModeSnapshot("libera", "#ircafe", "+ntm", "");
          assertEquals("+ntm", shownModes(panel));

          coordinator.refreshManagedChannelsCard("libera");
          panel.setChannelModeSnapshot("libera", "#ircafe", "", "");
          assertEquals("(Unknown)", shownModes(panel));
        });
  }

  @Test
  void refreshManagedChannelsCardMapsMostRecentActivityMode() {
    ChannelListPanel channelListPanel = mock(ChannelListPanel.class);
    ServerTreeDockable serverTree = mock(ServerTreeDockable.class);
    UserListStore userListStore = mock(UserListStore.class);
    UserListDockable usersDock = mock(UserListDockable.class);

    ChatChannelListCoordinator coordinator =
        new ChatChannelListCoordinator(
            channelListPanel,
            serverTree,
            new OutboundLineBus(),
            userListStore,
            usersDock,
            () -> TargetRef.channelList("libera"),
            sid -> "",
            (sid, channel) -> "",
            ChatChannelListCoordinatorTest::emptyBanListSnapshot);

    when(serverTree.managedChannelsForServer("libera")).thenReturn(List.of());
    when(serverTree.channelSortModeForServer("libera"))
        .thenReturn(ServerTreeDockable.ChannelSortMode.MOST_RECENT_ACTIVITY);

    coordinator.refreshManagedChannelsCard("libera");

    verify(channelListPanel)
        .setManagedChannels(
            eq("libera"), anyList(), eq(ChannelListPanel.ManagedSortMode.MOST_RECENT_ACTIVITY));
  }

  @Test
  void refreshManagedChannelsCardMapsMostUnreadModes() {
    ChannelListPanel channelListPanel = mock(ChannelListPanel.class);
    ServerTreeDockable serverTree = mock(ServerTreeDockable.class);
    UserListStore userListStore = mock(UserListStore.class);
    UserListDockable usersDock = mock(UserListDockable.class);

    ChatChannelListCoordinator coordinator =
        new ChatChannelListCoordinator(
            channelListPanel,
            serverTree,
            new OutboundLineBus(),
            userListStore,
            usersDock,
            () -> TargetRef.channelList("libera"),
            sid -> "",
            (sid, channel) -> "",
            ChatChannelListCoordinatorTest::emptyBanListSnapshot);

    when(serverTree.managedChannelsForServer("libera")).thenReturn(List.of());
    when(serverTree.channelSortModeForServer("libera"))
        .thenReturn(ServerTreeDockable.ChannelSortMode.MOST_UNREAD_MESSAGES);
    coordinator.refreshManagedChannelsCard("libera");
    verify(channelListPanel)
        .setManagedChannels(
            eq("libera"), anyList(), eq(ChannelListPanel.ManagedSortMode.MOST_UNREAD_MESSAGES));

    when(serverTree.channelSortModeForServer("libera"))
        .thenReturn(ServerTreeDockable.ChannelSortMode.MOST_UNREAD_NOTIFICATIONS);
    coordinator.refreshManagedChannelsCard("libera");
    verify(channelListPanel)
        .setManagedChannels(
            eq("libera"),
            anyList(),
            eq(ChannelListPanel.ManagedSortMode.MOST_UNREAD_NOTIFICATIONS));
  }

  @Test
  void refreshManagedChannelsCardUsesCustomModeForBlankServerId() {
    ChannelListPanel channelListPanel = mock(ChannelListPanel.class);
    UserListStore userListStore = mock(UserListStore.class);
    UserListDockable usersDock = mock(UserListDockable.class);
    ChatChannelListCoordinator coordinator =
        new ChatChannelListCoordinator(
            channelListPanel,
            null,
            new OutboundLineBus(),
            userListStore,
            usersDock,
            () -> TargetRef.channelList("libera"),
            sid -> "",
            (sid, channel) -> "",
            ChatChannelListCoordinatorTest::emptyBanListSnapshot);

    coordinator.refreshManagedChannelsCard("  ");

    verify(channelListPanel)
        .setManagedChannels(eq(""), anyList(), eq(ChannelListPanel.ManagedSortMode.CUSTOM));
  }

  @Test
  void bindJoinChannelCallbackUsesActiveTargetServerWhenPanelServerIsBlank() {
    ChannelListPanel channelListPanel = mock(ChannelListPanel.class);
    ServerTreeDockable serverTree = mock(ServerTreeDockable.class);
    UserListStore userListStore = mock(UserListStore.class);
    UserListDockable usersDock = mock(UserListDockable.class);
    OutboundLineBus outboundLineBus = mock(OutboundLineBus.class);
    FlowableProcessor<String> changes = PublishProcessor.<String>create().toSerialized();
    when(serverTree.managedChannelsChangedByServer()).thenReturn(changes.onBackpressureBuffer());
    when(channelListPanel.currentServerId()).thenReturn("");
    when(serverTree.managedChannelsForServer("libera")).thenReturn(List.of());
    when(serverTree.channelSortModeForServer("libera"))
        .thenReturn(ServerTreeDockable.ChannelSortMode.CUSTOM);

    ChatChannelListCoordinator coordinator =
        new ChatChannelListCoordinator(
            channelListPanel,
            serverTree,
            outboundLineBus,
            userListStore,
            usersDock,
            () -> new TargetRef("libera", "status"),
            sid -> "",
            (sid, channel) -> "",
            ChatChannelListCoordinatorTest::emptyBanListSnapshot);

    CompositeDisposable disposables = new CompositeDisposable();
    coordinator.bind(disposables);
    ChannelListActions actions = captureActions(channelListPanel);
    actions.joinChannel("#ircafe");

    TargetRef ref = new TargetRef("libera", "#ircafe");
    verify(serverTree).ensureNode(ref);
    verify(serverTree).setChannelDisconnected(ref, true);
    verify(serverTree).selectTarget(ref);
    verify(serverTree).requestJoinChannel(new TargetRef("libera", "#ircafe"));
    verify(channelListPanel)
        .setManagedChannels(eq("libera"), anyList(), eq(ChannelListPanel.ManagedSortMode.CUSTOM));
    disposables.dispose();
  }

  @Test
  void bindJoinChannelCallbackSelectsConnectedManagedChannelWithoutRejoin() {
    ChannelListPanel channelListPanel = mock(ChannelListPanel.class);
    ServerTreeDockable serverTree = mock(ServerTreeDockable.class);
    UserListStore userListStore = mock(UserListStore.class);
    UserListDockable usersDock = mock(UserListDockable.class);
    OutboundLineBus outboundLineBus = mock(OutboundLineBus.class);
    FlowableProcessor<String> changes = PublishProcessor.<String>create().toSerialized();
    when(serverTree.managedChannelsChangedByServer()).thenReturn(changes.onBackpressureBuffer());
    when(channelListPanel.currentServerId()).thenReturn("libera");
    when(serverTree.managedChannelsForServer("libera"))
        .thenReturn(List.of(new ServerTreeDockable.ManagedChannelEntry("#ircafe", false, true, 0)));

    ChatChannelListCoordinator coordinator =
        new ChatChannelListCoordinator(
            channelListPanel,
            serverTree,
            outboundLineBus,
            userListStore,
            usersDock,
            () -> TargetRef.channelList("libera"),
            sid -> "",
            (sid, channel) -> "",
            ChatChannelListCoordinatorTest::emptyBanListSnapshot);

    CompositeDisposable disposables = new CompositeDisposable();
    coordinator.bind(disposables);
    ChannelListActions actions = captureActions(channelListPanel);
    actions.joinChannel("#ircafe");

    TargetRef ref = new TargetRef("libera", "#ircafe");
    verify(serverTree).selectTarget(ref);
    verify(serverTree, never()).requestJoinChannel(ref);
    verify(serverTree, never()).setChannelDisconnected(ref, true);
    disposables.dispose();
  }

  @Test
  void bindJoinChannelCallbackReconnectsDetachedManagedChannelAndSelectsIt() {
    ChannelListPanel channelListPanel = mock(ChannelListPanel.class);
    ServerTreeDockable serverTree = mock(ServerTreeDockable.class);
    UserListStore userListStore = mock(UserListStore.class);
    UserListDockable usersDock = mock(UserListDockable.class);
    OutboundLineBus outboundLineBus = mock(OutboundLineBus.class);
    FlowableProcessor<String> changes = PublishProcessor.<String>create().toSerialized();
    when(serverTree.managedChannelsChangedByServer()).thenReturn(changes.onBackpressureBuffer());
    when(channelListPanel.currentServerId()).thenReturn("libera");
    when(serverTree.managedChannelsForServer("libera"))
        .thenReturn(List.of(new ServerTreeDockable.ManagedChannelEntry("#ircafe", true, true, 0)));
    when(serverTree.channelSortModeForServer("libera"))
        .thenReturn(ServerTreeDockable.ChannelSortMode.CUSTOM);

    ChatChannelListCoordinator coordinator =
        new ChatChannelListCoordinator(
            channelListPanel,
            serverTree,
            outboundLineBus,
            userListStore,
            usersDock,
            () -> TargetRef.channelList("libera"),
            sid -> "",
            (sid, channel) -> "",
            ChatChannelListCoordinatorTest::emptyBanListSnapshot);

    CompositeDisposable disposables = new CompositeDisposable();
    coordinator.bind(disposables);
    ChannelListActions actions = captureActions(channelListPanel);
    actions.joinChannel("#ircafe");

    TargetRef ref = new TargetRef("libera", "#ircafe");
    verify(serverTree).ensureNode(ref);
    verify(serverTree).setChannelDisconnected(ref, true);
    verify(serverTree).selectTarget(ref);
    verify(serverTree).requestJoinChannel(ref);
    disposables.dispose();
  }

  @Test
  void bindAddChannelCallbackMarksChannelDetachedBeforeJoin() {
    ChannelListPanel channelListPanel = mock(ChannelListPanel.class);
    ServerTreeDockable serverTree = mock(ServerTreeDockable.class);
    UserListStore userListStore = mock(UserListStore.class);
    UserListDockable usersDock = mock(UserListDockable.class);
    OutboundLineBus outboundLineBus = mock(OutboundLineBus.class);
    FlowableProcessor<String> changes = PublishProcessor.<String>create().toSerialized();
    when(serverTree.managedChannelsChangedByServer()).thenReturn(changes.onBackpressureBuffer());
    when(channelListPanel.currentServerId()).thenReturn("libera");
    when(serverTree.managedChannelsForServer("libera")).thenReturn(List.of());
    when(serverTree.channelSortModeForServer("libera"))
        .thenReturn(ServerTreeDockable.ChannelSortMode.CUSTOM);

    ChatChannelListCoordinator coordinator =
        new ChatChannelListCoordinator(
            channelListPanel,
            serverTree,
            outboundLineBus,
            userListStore,
            usersDock,
            () -> TargetRef.channelList("libera"),
            sid -> "",
            (sid, channel) -> "",
            ChatChannelListCoordinatorTest::emptyBanListSnapshot);

    CompositeDisposable disposables = new CompositeDisposable();
    coordinator.bind(disposables);
    ChannelListActions actions = captureActions(channelListPanel);
    actions.addChannel("#ircafe");

    TargetRef ref = new TargetRef("libera", "#ircafe");
    verify(serverTree).ensureNode(ref);
    verify(serverTree).setChannelAutoReattach(ref, true);
    verify(serverTree).setChannelDisconnected(ref, true);
    verify(serverTree).requestJoinChannel(ref);
    disposables.dispose();
  }

  @Test
  @ResourceLock("RxJavaPlugins")
  void bindRunListCallbackSelectsChannelListAndEmitsListCommand() {
    TestScheduler scheduler = new TestScheduler();
    RxJavaPlugins.setComputationSchedulerHandler(ignored -> scheduler);
    ChannelListPanel channelListPanel = mock(ChannelListPanel.class);
    ServerTreeDockable serverTree = mock(ServerTreeDockable.class);
    UserListStore userListStore = mock(UserListStore.class);
    UserListDockable usersDock = mock(UserListDockable.class);
    OutboundLineBus outboundLineBus = new OutboundLineBus();
    TestSubscriber<String> outbound = outboundLineBus.stream().test();
    FlowableProcessor<String> changes = PublishProcessor.<String>create().toSerialized();
    when(serverTree.managedChannelsChangedByServer()).thenReturn(changes.onBackpressureBuffer());
    when(channelListPanel.currentServerId()).thenReturn("libera");

    ChatChannelListCoordinator coordinator =
        new ChatChannelListCoordinator(
            channelListPanel,
            serverTree,
            outboundLineBus,
            userListStore,
            usersDock,
            () -> TargetRef.channelList("libera"),
            sid -> "",
            (sid, channel) -> "",
            ChatChannelListCoordinatorTest::emptyBanListSnapshot);

    CompositeDisposable disposables = new CompositeDisposable();
    try {
      coordinator.bind(disposables);
      ChannelListActions actions = captureActions(channelListPanel);
      actions.runList();

      verify(serverTree).selectTarget(TargetRef.channelList("libera"));
      scheduler.advanceTimeBy(150, TimeUnit.MILLISECONDS);
      outbound.assertValue("/list");
    } finally {
      disposables.dispose();
      RxJavaPlugins.reset();
    }
  }

  @Test
  void bindBanListRefreshCallbackSelectsListTargetAndEmitsModeCommand() {
    ChannelListPanel channelListPanel = mock(ChannelListPanel.class);
    ServerTreeDockable serverTree = mock(ServerTreeDockable.class);
    UserListStore userListStore = mock(UserListStore.class);
    UserListDockable usersDock = mock(UserListDockable.class);
    OutboundLineBus outboundLineBus = mock(OutboundLineBus.class);
    FlowableProcessor<String> changes = PublishProcessor.<String>create().toSerialized();
    when(serverTree.managedChannelsChangedByServer()).thenReturn(changes.onBackpressureBuffer());
    when(channelListPanel.currentServerId()).thenReturn("libera");

    ChatChannelListCoordinator coordinator =
        new ChatChannelListCoordinator(
            channelListPanel,
            serverTree,
            outboundLineBus,
            userListStore,
            usersDock,
            () -> TargetRef.channelList("libera"),
            sid -> "",
            (sid, channel) -> "",
            ChatChannelListCoordinatorTest::emptyBanListSnapshot);

    CompositeDisposable disposables = new CompositeDisposable();
    coordinator.bind(disposables);
    ChannelListActions actions = captureActions(channelListPanel);
    actions.refreshBanList("", "#ircafe");

    verify(serverTree).selectTarget(TargetRef.channelList("libera"));
    verify(outboundLineBus).emit("/mode #ircafe +b");
    disposables.dispose();
  }

  @Test
  void bindModeRefreshCallbackEmitsModeQuery() {
    ChannelListPanel channelListPanel = mock(ChannelListPanel.class);
    ServerTreeDockable serverTree = mock(ServerTreeDockable.class);
    UserListStore userListStore = mock(UserListStore.class);
    UserListDockable usersDock = mock(UserListDockable.class);
    OutboundLineBus outboundLineBus = mock(OutboundLineBus.class);
    FlowableProcessor<String> changes = PublishProcessor.<String>create().toSerialized();
    when(serverTree.managedChannelsChangedByServer()).thenReturn(changes.onBackpressureBuffer());
    when(channelListPanel.currentServerId()).thenReturn("libera");

    ChatChannelListCoordinator coordinator =
        new ChatChannelListCoordinator(
            channelListPanel,
            serverTree,
            outboundLineBus,
            userListStore,
            usersDock,
            () -> TargetRef.channelList("libera"),
            sid -> "",
            (sid, channel) -> "",
            ChatChannelListCoordinatorTest::emptyBanListSnapshot);

    CompositeDisposable disposables = new CompositeDisposable();
    coordinator.bind(disposables);
    ChannelListActions actions = captureActions(channelListPanel);
    actions.refreshChannelModes("", "#ircafe");

    verify(outboundLineBus).emit("/mode #ircafe");
    disposables.dispose();
  }

  @Test
  void bindModeRefreshCallbackUsesDirectServerSendWhenCoordinatorHasIrcContext() {
    ChannelListPanel channelListPanel = mock(ChannelListPanel.class);
    ServerTreeDockable serverTree = mock(ServerTreeDockable.class);
    UserListStore userListStore = mock(UserListStore.class);
    UserListDockable usersDock = mock(UserListDockable.class);
    OutboundLineBus outboundLineBus = mock(OutboundLineBus.class);
    IrcMediatorInteractionPort irc = mock(IrcMediatorInteractionPort.class);
    ModeRoutingPort modeRoutingState = mock(ModeRoutingPort.class);
    FlowableProcessor<String> changes = PublishProcessor.<String>create().toSerialized();
    when(serverTree.managedChannelsChangedByServer()).thenReturn(changes.onBackpressureBuffer());
    when(channelListPanel.currentServerId()).thenReturn("libera");
    CompletableSubject pending = CompletableSubject.create();
    when(irc.sendRaw("libera", "MODE #ircafe")).thenReturn(pending);

    ChatChannelListCoordinator coordinator =
        new ChatChannelListCoordinator(
            channelListPanel,
            serverTree,
            outboundLineBus,
            userListStore,
            usersDock,
            () -> new TargetRef("other", "status"),
            sid -> "",
            (sid, channel) -> "",
            ChatChannelListCoordinatorTest::emptyBanListSnapshot,
            irc,
            modeRoutingState);

    CompositeDisposable disposables = new CompositeDisposable();
    coordinator.bind(disposables);
    ChannelListActions actions = captureActions(channelListPanel);
    actions.refreshChannelModes("libera", "#ircafe");

    verify(modeRoutingState)
        .putPendingModeTarget(eq("libera"), eq("#ircafe"), eq(new TargetRef("libera", "#ircafe")));
    verify(irc).sendRaw("libera", "MODE #ircafe");
    verify(outboundLineBus, never()).emit(anyString());
    assertTrue(pending.hasObservers());
    disposables.dispose();
    assertFalse(pending.hasObservers());
  }

  @Test
  void bindModeSetCallbackEmitsModeSetCommand() {
    ChannelListPanel channelListPanel = mock(ChannelListPanel.class);
    ServerTreeDockable serverTree = mock(ServerTreeDockable.class);
    UserListStore userListStore = mock(UserListStore.class);
    UserListDockable usersDock = mock(UserListDockable.class);
    OutboundLineBus outboundLineBus = mock(OutboundLineBus.class);
    FlowableProcessor<String> changes = PublishProcessor.<String>create().toSerialized();
    when(serverTree.managedChannelsChangedByServer()).thenReturn(changes.onBackpressureBuffer());
    when(channelListPanel.currentServerId()).thenReturn("libera");

    ChatChannelListCoordinator coordinator =
        new ChatChannelListCoordinator(
            channelListPanel,
            serverTree,
            outboundLineBus,
            userListStore,
            usersDock,
            () -> TargetRef.channelList("libera"),
            sid -> "",
            (sid, channel) -> "",
            ChatChannelListCoordinatorTest::emptyBanListSnapshot);

    CompositeDisposable disposables = new CompositeDisposable();
    coordinator.bind(disposables);
    ChannelListActions actions = captureActions(channelListPanel);
    actions.setChannelModes("", "#ircafe", "+m");

    verify(outboundLineBus).emit("/mode #ircafe +m");
    disposables.dispose();
  }

  @Test
  void bindCanEditModesPredicateReturnsTrueForOperatorLikePrefixes() {
    ChannelListPanel channelListPanel = mock(ChannelListPanel.class);
    ServerTreeDockable serverTree = mock(ServerTreeDockable.class);
    UserListStore userListStore = mock(UserListStore.class);
    UserListDockable usersDock = mock(UserListDockable.class);
    OutboundLineBus outboundLineBus = mock(OutboundLineBus.class);
    FlowableProcessor<String> changes = PublishProcessor.<String>create().toSerialized();
    when(serverTree.managedChannelsChangedByServer()).thenReturn(changes.onBackpressureBuffer());
    when(channelListPanel.currentServerId()).thenReturn("libera");
    when(userListStore.get("libera", "#ircafe"))
        .thenReturn(List.of(new NickInfo("me", "@", null, null)));

    ChatChannelListCoordinator coordinator =
        new ChatChannelListCoordinator(
            channelListPanel,
            serverTree,
            outboundLineBus,
            userListStore,
            usersDock,
            () -> TargetRef.channelList("libera"),
            sid -> "me",
            (sid, channel) -> "",
            ChatChannelListCoordinatorTest::emptyBanListSnapshot);

    CompositeDisposable disposables = new CompositeDisposable();
    coordinator.bind(disposables);
    BiPredicate<String, String> canEdit = captureCanEditModesCallback(channelListPanel);

    org.junit.jupiter.api.Assertions.assertTrue(canEdit.test("libera", "#ircafe"));
    disposables.dispose();
  }

  @Test
  void bindTreeModeDetailsRequestSelectsChannelListAndOpensDetails() {
    ChannelListPanel channelListPanel = mock(ChannelListPanel.class);
    ServerTreeDockable serverTree = mock(ServerTreeDockable.class);
    UserListStore userListStore = mock(UserListStore.class);
    UserListDockable usersDock = mock(UserListDockable.class);
    OutboundLineBus outboundLineBus = mock(OutboundLineBus.class);
    FlowableProcessor<String> changes = PublishProcessor.<String>create().toSerialized();
    FlowableProcessor<TargetRef> modeDetails = PublishProcessor.<TargetRef>create().toSerialized();
    when(serverTree.managedChannelsChangedByServer()).thenReturn(changes.onBackpressureBuffer());
    when(serverTree.channelModeDetailsRequests()).thenReturn(modeDetails.onBackpressureBuffer());
    when(serverTree.managedChannelsForServer("libera")).thenReturn(List.of());
    when(serverTree.channelSortModeForServer("libera"))
        .thenReturn(ServerTreeDockable.ChannelSortMode.CUSTOM);

    ChatChannelListCoordinator coordinator =
        new ChatChannelListCoordinator(
            channelListPanel,
            serverTree,
            outboundLineBus,
            userListStore,
            usersDock,
            () -> TargetRef.channelList("libera"),
            sid -> "",
            (sid, channel) -> "",
            ChatChannelListCoordinatorTest::emptyBanListSnapshot);

    CompositeDisposable disposables = new CompositeDisposable();
    coordinator.bind(disposables);
    modeDetails.onNext(new TargetRef("libera", "#ircafe"));

    verify(serverTree, never()).selectTarget(TargetRef.channelList("libera"));
    verify(channelListPanel).showChannelDetails("libera", "#ircafe");
    disposables.dispose();
  }

  @Test
  void bindTreeModeRefreshRequestPreservesSelectionAndEmitsModeCommand() {
    ChannelListPanel channelListPanel = mock(ChannelListPanel.class);
    ServerTreeDockable serverTree = mock(ServerTreeDockable.class);
    UserListStore userListStore = mock(UserListStore.class);
    UserListDockable usersDock = mock(UserListDockable.class);
    OutboundLineBus outboundLineBus = mock(OutboundLineBus.class);
    FlowableProcessor<String> changes = PublishProcessor.<String>create().toSerialized();
    FlowableProcessor<TargetRef> modeRefresh = PublishProcessor.<TargetRef>create().toSerialized();
    when(serverTree.managedChannelsChangedByServer()).thenReturn(changes.onBackpressureBuffer());
    when(serverTree.channelModeRefreshRequests()).thenReturn(modeRefresh.onBackpressureBuffer());

    ChatChannelListCoordinator coordinator =
        new ChatChannelListCoordinator(
            channelListPanel,
            serverTree,
            outboundLineBus,
            userListStore,
            usersDock,
            () -> TargetRef.channelList("libera"),
            sid -> "",
            (sid, channel) -> "",
            ChatChannelListCoordinatorTest::emptyBanListSnapshot);

    CompositeDisposable disposables = new CompositeDisposable();
    coordinator.bind(disposables);
    modeRefresh.onNext(new TargetRef("libera", "#ircafe"));

    verify(serverTree, never()).selectTarget(any(TargetRef.class));
    verify(outboundLineBus).emit("/mode #ircafe");
    disposables.dispose();
  }

  @Test
  void bindTreeModeRefreshRequestUsesDirectServerSendWhenCoordinatorHasIrcContext() {
    ChannelListPanel channelListPanel = mock(ChannelListPanel.class);
    ServerTreeDockable serverTree = mock(ServerTreeDockable.class);
    UserListStore userListStore = mock(UserListStore.class);
    UserListDockable usersDock = mock(UserListDockable.class);
    OutboundLineBus outboundLineBus = mock(OutboundLineBus.class);
    IrcMediatorInteractionPort irc = mock(IrcMediatorInteractionPort.class);
    ModeRoutingPort modeRoutingState = mock(ModeRoutingPort.class);
    FlowableProcessor<String> changes = PublishProcessor.<String>create().toSerialized();
    FlowableProcessor<TargetRef> modeRefresh = PublishProcessor.<TargetRef>create().toSerialized();
    when(serverTree.managedChannelsChangedByServer()).thenReturn(changes.onBackpressureBuffer());
    when(serverTree.channelModeRefreshRequests()).thenReturn(modeRefresh.onBackpressureBuffer());
    when(irc.sendRaw("libera", "MODE #ircafe")).thenReturn(Completable.complete());

    ChatChannelListCoordinator coordinator =
        new ChatChannelListCoordinator(
            channelListPanel,
            serverTree,
            outboundLineBus,
            userListStore,
            usersDock,
            () -> TargetRef.channelList("libera"),
            sid -> "",
            (sid, channel) -> "",
            ChatChannelListCoordinatorTest::emptyBanListSnapshot,
            irc,
            modeRoutingState);

    CompositeDisposable disposables = new CompositeDisposable();
    coordinator.bind(disposables);
    modeRefresh.onNext(new TargetRef("libera", "#ircafe"));

    verify(serverTree, never()).selectTarget(any(TargetRef.class));
    verify(modeRoutingState)
        .putPendingModeTarget(eq("libera"), eq("#ircafe"), eq(new TargetRef("libera", "#ircafe")));
    verify(irc).sendRaw("libera", "MODE #ircafe");
    verify(outboundLineBus, never()).emit(anyString());
    disposables.dispose();
  }

  @Test
  void bindTreeModeSetRequestEmitsModeSetCommandWhenEditable() {
    ChannelListPanel channelListPanel = mock(ChannelListPanel.class);
    ServerTreeDockable serverTree = mock(ServerTreeDockable.class);
    UserListStore userListStore = mock(UserListStore.class);
    UserListDockable usersDock = mock(UserListDockable.class);
    OutboundLineBus outboundLineBus = mock(OutboundLineBus.class);
    FlowableProcessor<String> changes = PublishProcessor.<String>create().toSerialized();
    FlowableProcessor<ServerTreeDockable.ChannelModeSetRequest> modeSet =
        PublishProcessor.<ServerTreeDockable.ChannelModeSetRequest>create().toSerialized();
    when(serverTree.managedChannelsChangedByServer()).thenReturn(changes.onBackpressureBuffer());
    when(serverTree.channelModeSetRequests()).thenReturn(modeSet.onBackpressureBuffer());
    when(userListStore.get("libera", "#ircafe"))
        .thenReturn(List.of(new NickInfo("me", "@", null, null)));

    ChatChannelListCoordinator coordinator =
        new ChatChannelListCoordinator(
            channelListPanel,
            serverTree,
            outboundLineBus,
            userListStore,
            usersDock,
            () -> TargetRef.channelList("libera"),
            sid -> "me",
            (sid, channel) -> "",
            ChatChannelListCoordinatorTest::emptyBanListSnapshot);

    CompositeDisposable disposables = new CompositeDisposable();
    coordinator.bind(disposables);
    modeSet.onNext(
        new ServerTreeDockable.ChannelModeSetRequest(new TargetRef("libera", "#ircafe"), "+m"));

    verify(serverTree).selectTarget(TargetRef.channelList("libera"));
    verify(outboundLineBus).emit("/mode #ircafe +m");
    disposables.dispose();
  }

  @Test
  void bindTreeModeSetRequestUsesDirectServerSendWhenCoordinatorHasIrcContext() {
    ChannelListPanel channelListPanel = mock(ChannelListPanel.class);
    ServerTreeDockable serverTree = mock(ServerTreeDockable.class);
    UserListStore userListStore = mock(UserListStore.class);
    UserListDockable usersDock = mock(UserListDockable.class);
    OutboundLineBus outboundLineBus = mock(OutboundLineBus.class);
    IrcMediatorInteractionPort irc = mock(IrcMediatorInteractionPort.class);
    ModeRoutingPort modeRoutingState = mock(ModeRoutingPort.class);
    FlowableProcessor<String> changes = PublishProcessor.<String>create().toSerialized();
    FlowableProcessor<ServerTreeDockable.ChannelModeSetRequest> modeSet =
        PublishProcessor.<ServerTreeDockable.ChannelModeSetRequest>create().toSerialized();
    when(serverTree.managedChannelsChangedByServer()).thenReturn(changes.onBackpressureBuffer());
    when(serverTree.channelModeSetRequests()).thenReturn(modeSet.onBackpressureBuffer());
    when(userListStore.get("libera", "#ircafe"))
        .thenReturn(List.of(new NickInfo("me", "@", null, null)));
    when(irc.sendRaw("libera", "MODE #ircafe +m")).thenReturn(Completable.complete());

    ChatChannelListCoordinator coordinator =
        new ChatChannelListCoordinator(
            channelListPanel,
            serverTree,
            outboundLineBus,
            userListStore,
            usersDock,
            () -> TargetRef.channelList("libera"),
            sid -> "me",
            (sid, channel) -> "",
            ChatChannelListCoordinatorTest::emptyBanListSnapshot,
            irc,
            modeRoutingState);

    CompositeDisposable disposables = new CompositeDisposable();
    coordinator.bind(disposables);
    modeSet.onNext(
        new ServerTreeDockable.ChannelModeSetRequest(new TargetRef("libera", "#ircafe"), "+m"));

    verify(serverTree).selectTarget(TargetRef.channelList("libera"));
    verify(irc).sendRaw("libera", "MODE #ircafe +m");
    verify(outboundLineBus, never()).emit(anyString());
    disposables.dispose();
  }

  @Test
  void bindManagedChannelSelectedCallbackUpdatesUsersDock() {
    ChannelListPanel channelListPanel = mock(ChannelListPanel.class);
    ServerTreeDockable serverTree = mock(ServerTreeDockable.class);
    UserListStore userListStore = mock(UserListStore.class);
    UserListDockable usersDock = mock(UserListDockable.class);
    OutboundLineBus outboundLineBus = mock(OutboundLineBus.class);
    FlowableProcessor<String> changes = PublishProcessor.<String>create().toSerialized();
    when(serverTree.managedChannelsChangedByServer()).thenReturn(changes.onBackpressureBuffer());
    when(channelListPanel.currentServerId()).thenReturn("libera");
    when(userListStore.get("libera", "#ircafe")).thenReturn(List.of());

    ChatChannelListCoordinator coordinator =
        new ChatChannelListCoordinator(
            channelListPanel,
            serverTree,
            outboundLineBus,
            userListStore,
            usersDock,
            () -> TargetRef.channelList("libera"),
            sid -> "",
            (sid, channel) -> "",
            ChatChannelListCoordinatorTest::emptyBanListSnapshot);

    CompositeDisposable disposables = new CompositeDisposable();
    coordinator.bind(disposables);
    ChannelListActions actions = captureActions(channelListPanel);
    actions.managedChannelSelected("#ircafe");

    verify(usersDock).setChannel(new TargetRef("libera", "#ircafe"));
    verify(usersDock).setNicks(List.of());
    disposables.dispose();
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  private static BiPredicate<String, String> captureCanEditModesCallback(
      ChannelListPanel channelListPanel) {
    ArgumentCaptor<BiPredicate> captor = ArgumentCaptor.forClass(BiPredicate.class);
    verify(channelListPanel).setCanEditChannelModes(captor.capture());
    return captor.getValue();
  }

  @Test
  void managedChannelActionsReachTheServerTree() {
    ChannelListPanel channelListPanel = mock(ChannelListPanel.class);
    ServerTreeDockable serverTree = mock(ServerTreeDockable.class);
    when(serverTree.managedChannelsChangedByServer()).thenReturn(Flowable.never());
    when(channelListPanel.currentServerId()).thenReturn("libera");
    ChannelListPanel.BanListSnapshot bans =
        new ChannelListPanel.BanListSnapshot(List.of(), "two bans");
    ChatChannelListCoordinator coordinator =
        new ChatChannelListCoordinator(
            channelListPanel,
            serverTree,
            mock(OutboundLineBus.class),
            mock(UserListStore.class),
            mock(UserListDockable.class),
            () -> null,
            sid -> "",
            (sid, channel) -> "topic of " + sid + channel,
            (sid, channel) -> bans);
    CompositeDisposable disposables = new CompositeDisposable();
    coordinator.bind(disposables);
    ChannelListActions actions = captureActions(channelListPanel);
    TargetRef channel = new TargetRef("libera", "#ircafe");

    actions.reconnectChannel("#ircafe");
    verify(serverTree).requestJoinChannel(channel);
    actions.disconnectChannel("#ircafe");
    verify(serverTree).requestDisconnectChannel(channel);
    actions.closeChannel("#ircafe");
    verify(serverTree).requestCloseChannel(channel);
    actions.setAutoReattach("#ircafe", true);
    verify(serverTree).setChannelAutoReattach(channel, true);
    actions.setSortMode(ChannelListPanel.ManagedSortMode.ALPHABETICAL);
    verify(serverTree)
        .setChannelSortModeForServer("libera", ServerTreeDockable.ChannelSortMode.ALPHABETICAL);
    actions.setCustomOrder(List.of("#b", "#a"));
    verify(serverTree).setChannelCustomOrderForServer("libera", List.of("#b", "#a"));
    actions.runListCommand("/list rust");
    verify(serverTree).selectTarget(TargetRef.channelList("libera"));
    assertEquals("topic of libera#ircafe", actions.topic("", "#ircafe"));
    assertEquals(bans, actions.banList("libera", "#ircafe"));
    disposables.dispose();
  }

  private static ChannelListActions captureActions(ChannelListPanel channelListPanel) {
    ArgumentCaptor<ChannelListActions> captor = ArgumentCaptor.forClass(ChannelListActions.class);
    verify(channelListPanel).setActions(captor.capture());
    return captor.getValue();
  }

  private static ChannelListPanel.BanListSnapshot emptyBanListSnapshot(
      String serverId, String channel) {
    return ChannelListPanel.BanListSnapshot.empty();
  }

  private static Object shownModes(ChannelListPanel panel) {
    JTable table = findManagedTable(panel);
    return table.getValueAt(0, table.getColumn("Modes").getModelIndex());
  }

  private static JTable findManagedTable(Container parent) {
    for (Component child : parent.getComponents()) {
      if (child instanceof JTable table && table.getColumnCount() > 3) return table;
      if (child instanceof Container container) {
        JTable found = findManagedTable(container);
        if (found != null) return found;
      }
    }
    return null;
  }
}

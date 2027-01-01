package cafe.woden.ircclient.ui.servertree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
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
import cafe.woden.ircclient.ui.servertree.model.ServerTreeQuasselNetworkNodeData;
import cafe.woden.ircclient.ui.servertree.resolver.ServerTreeQuasselNetworkParentResolver.NetworkPresentation;
import io.reactivex.rxjava3.processors.PublishProcessor;
import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Checks the network nodes below a Quassel server in a real tree. */
class ServerTreeDockableQuasselNetworksTest {

  private static final String NO_NETWORKS = "No Quassel networks configured";
  private static final NetworkPresentation LIBERA =
      new NetworkPresentation("libera", "Libera", true, true);
  private static final NetworkPresentation OFTC =
      new NetworkPresentation("oftc", "OFTC", false, true);
  private static final ServerEntry CORE =
      ServerEntry.persistent(
          IrcPropertiesTestFixtures.serverBuilder("core")
              .backend(IrcProperties.Server.Backend.QUASSEL_CORE)
              .build());

  private static final TargetRef JAVA = new TargetRef("core", "#java");
  private static final TargetRef KOTLIN = new TargetRef("core", "#kotlin");
  private static final TargetRef ALICE = new TargetRef("core", "alice");
  private static final TargetRef BOB = new TargetRef("core", "bob");

  private final PublishProcessor<List<ServerEntry>> catalogUpdates = PublishProcessor.create();
  private ServerTreeDockable dockable;

  @BeforeEach
  void openTree() throws Exception {
    ServerCatalog catalog = mock(ServerCatalog.class);
    when(catalog.entries()).thenReturn(List.of(CORE));
    when(catalog.updates()).thenReturn(catalogUpdates);
    when(catalog.findEntry(any())).thenReturn(Optional.of(CORE));
    dockable =
        onEdt(() ->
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
    onEdt(() -> null);
  }

  @AfterEach
  void closeTree() throws Exception {
    onEdt(() -> {
      dockable.shutdown();
      return null;
    });
  }

  @Test
  void showsExactlyTheNetworksOfTheLatestSync() throws Exception {
    // Called from the test thread, so this also checks the move to the event thread.
    dockable.syncQuasselNetworks(" core ", List.of(LIBERA, OFTC));
    assertEquals(List.of("Libera", "OFTC"), networkLabels());

    dockable.syncQuasselNetworks("core", List.of(OFTC));
    assertEquals(List.of("OFTC"), networkLabels());

    dockable.syncQuasselNetworks("core", null);
    assertEquals(List.of(), networkLabels());
  }

  @Test
  void syncsRightAwayOnTheEventThread() throws Exception {
    List<String> labels =
        onEdt(() -> {
          dockable.syncQuasselNetworks("core", List.of(LIBERA));
          return labelsOf(allNodes());
        });

    assertEquals(List.of("Libera"), labels);
  }

  @Test
  void ignoresUnknownServers() throws Exception {
    dockable.syncQuasselNetworks("elsewhere", List.of(LIBERA));
    dockable.syncQuasselNetworks(" ", List.of(LIBERA));
    dockable.syncQuasselNetworks(null, List.of(LIBERA));

    assertEquals(List.of(), networkLabels());
  }

  @Test
  void saysThereAreNoNetworksOnlyWhileConnected() throws Exception {
    dockable.syncQuasselNetworks("core", List.of());
    assertEquals(List.of(), networkLabels());

    setConnected();
    dockable.syncQuasselNetworks("core", List.of());
    assertEquals(List.of(NO_NETWORKS), networkLabels());

    dockable.syncQuasselNetworks("core", List.of(LIBERA));
    assertEquals(List.of("Libera"), networkLabels());
  }

  @Test
  void startsOverWhenAServerIsRemovedAndAddedAgain() throws Exception {
    dockable.syncQuasselNetworks("core", List.of(LIBERA));
    assertEquals(List.of("Libera"), networkLabels());

    updateCatalog(List.of());
    assertEquals(List.of(), networkLabels());
    updateCatalog(List.of(CORE));
    assertEquals(List.of(), networkLabels());

    dockable.syncQuasselNetworks("core", List.of(LIBERA));
    assertEquals(List.of("Libera"), networkLabels());
  }

  @Test
  void putsChannelsBelowTheirNetwork() throws Exception {
    dockable.syncQuasselNetworks("core", List.of(LIBERA, OFTC));
    TargetRef channel = new TargetRef("core", "#java{net:oftc}");
    onEdt(() -> {
      dockable.ensureNode(channel);
      return null;
    });

    assertTrue(networkNode("oftc").isNodeDescendant(node(channel)));
  }

  @Test
  void addsAChannelListForChannelsOpenedBeforeAnyNetworkIsKnown() throws Exception {
    open(JAVA, KOTLIN);

    DefaultMutableTreeNode channelList = node(TargetRef.channelList("core"));
    assertEquals("core", ((DefaultMutableTreeNode) channelList.getParent()).getUserObject());
    assertSame(channelList, node(JAVA).getParent());
    assertSame(channelList, node(KOTLIN).getParent());
  }

  @Test
  void movesChannelsBelowTheFirstNetworkOnceItIsKnown() throws Exception {
    open(JAVA, KOTLIN);
    List<TargetRef> announced = new ArrayList<>();
    onEdt(() -> {
      dockable.selectTarget(JAVA);
      return dockable.selectionStream().skip(1).subscribe(announced::add);
    });

    dockable.syncQuasselNetworks("core", List.of(LIBERA, OFTC));

    assertChannelsShownBelow("libera", JAVA, KOTLIN);
    assertEquals(new TreePath(node(JAVA).getPath()), selection());
    assertEquals(List.of(), announced);
  }

  @Test
  void movesChannelsBelowANetworkFoundThroughAConversation() throws Exception {
    open(JAVA, KOTLIN, new TargetRef("core", "alice{net:libera}"));

    assertChannelsShownBelow("libera", JAVA, KOTLIN);
  }

  @Test
  void selectsTheChannelListOfTheNetworkInsteadOfTheReplacedOne() throws Exception {
    open(JAVA);
    TreePath replaced = new TreePath(node(TargetRef.channelList("core")).getPath());
    onEdt(() -> {
      tree(dockable).setSelectionPath(replaced);
      return null;
    });

    dockable.syncQuasselNetworks("core", List.of(LIBERA));

    assertEquals(
        new TreePath(node(TargetRef.channelList("core", "libera")).getPath()), selection());
  }

  @Test
  void keepsChannelsWhileThereAreNoNetworks() throws Exception {
    open(JAVA);

    dockable.syncQuasselNetworks("core", List.of());
    open(KOTLIN);
    assertSame(node(JAVA).getParent(), node(KOTLIN).getParent());

    dockable.syncQuasselNetworks("core", List.of(LIBERA));
    assertChannelsShownBelow("libera", JAVA, KOTLIN);
  }

  @Test
  void keepsChannelsWhenASettingChangesBeforeAnyNetworkIsKnown() throws Exception {
    open(JAVA);

    onEdt(() -> {
      dockable.setDccTransfersNodesVisible(true);
      return null;
    });
    assertSame(node(TargetRef.channelList("core")), node(JAVA).getParent());

    dockable.syncQuasselNetworks("core", List.of(LIBERA));
    assertSame(node(TargetRef.channelList("core", "libera")), node(JAVA).getParent());
  }

  @Test
  void showsNoPrivateMessagesGroupOfTheServerWithoutPrivateChats() throws Exception {
    assertEquals(0, privateMessagesGroupsOfServer());

    dockable.syncQuasselNetworks("core", List.of(LIBERA));
    open(ALICE);

    assertEquals(0, privateMessagesGroupsOfServer());
    assertPrivateChatsShownBelow("libera", ALICE);
  }

  @Test
  void movesPrivateChatsBelowTheFirstNetworkOnceItIsKnown() throws Exception {
    open(ALICE, BOB);
    assertShown(ALICE, BOB);
    assertEquals(1, privateMessagesGroupsOfServer());
    onEdt(() -> {
      dockable.selectTarget(ALICE);
      return null;
    });

    dockable.syncQuasselNetworks("core", List.of(LIBERA, OFTC));

    assertPrivateChatsShownBelow("libera", ALICE, BOB);
    assertEquals(new TreePath(node(ALICE).getPath()), selection());
  }

  @Test
  void movesPrivateChatsBelowANetworkFoundThroughAConversation() throws Exception {
    open(ALICE, BOB, new TargetRef("core", "#rust{net:libera}"));

    assertPrivateChatsShownBelow("libera", ALICE, BOB);
  }

  @Test
  void keepsPrivateChatsWhenASettingChangesBeforeAnyNetworkIsKnown() throws Exception {
    open(ALICE);
    dockable.syncQuasselNetworks("core", List.of());

    onEdt(() -> {
      dockable.setDccTransfersNodesVisible(true);
      return null;
    });
    open(BOB);
    assertShown(ALICE, BOB);

    dockable.syncQuasselNetworks("core", List.of(LIBERA));
    assertPrivateChatsShownBelow("libera", ALICE, BOB);
  }

  private void assertPrivateChatsShownBelow(String token, TargetRef... chats) throws Exception {
    DefaultMutableTreeNode group = (DefaultMutableTreeNode) node(chats[0]).getParent();
    assertSame(networkNode(token), group.getParent());
    assertEquals(List.of(chats), refsIn(group));
    assertShown(chats);
    assertEquals(0, privateMessagesGroupsOfServer());
  }

  private long privateMessagesGroupsOfServer() throws Exception {
    return nodes().stream()
        .filter(node -> "Private messages".equalsIgnoreCase(node.toString()))
        .filter(node -> "core".equals(((DefaultMutableTreeNode) node.getParent()).getUserObject()))
        .count();
  }

  private void assertShown(TargetRef... refs) throws Exception {
    for (TargetRef ref : refs) {
      TreePath path = new TreePath(node(ref).getPath());
      assertTrue(onEdt(() -> tree(dockable).isVisible(path)), ref::toString);
    }
  }

  private static List<TargetRef> refsIn(DefaultMutableTreeNode parent) {
    return Collections.list(parent.children()).stream()
        .map(DefaultMutableTreeNode.class::cast)
        .map(node -> ((ServerTreeNodeData) node.getUserObject()).ref)
        .toList();
  }

  private void open(TargetRef... refs) throws Exception {
    onEdt(() -> {
      List.of(refs).forEach(dockable::ensureNode);
      return null;
    });
  }

  private TreePath selection() throws Exception {
    return onEdt(() -> tree(dockable).getSelectionPath());
  }

  /** Checks that the network has exactly these channels, and the server no list of its own. */
  private void assertChannelsShownBelow(String token, TargetRef... channels) throws Exception {
    DefaultMutableTreeNode channelList = node(TargetRef.channelList("core", token));
    assertSame(networkNode(token), channelList.getParent());
    assertEquals(List.of(channels), refsIn(channelList));
    assertShown(channels);
    assertTrue(
        nodes().stream()
            .noneMatch(node ->
                node.getUserObject() instanceof ServerTreeNodeData data
                    && TargetRef.channelList("core").equals(data.ref)));
  }

  private DefaultMutableTreeNode node(TargetRef ref) throws Exception {
    return nodes().stream()
        .filter(
            node -> node.getUserObject() instanceof ServerTreeNodeData data && ref.equals(data.ref))
        .findFirst()
        .orElseThrow();
  }

  @Test
  void keepsNameAndStateWhenConversationsAreOpened() throws Exception {
    dockable.syncQuasselNetworks("core", List.of(LIBERA, OFTC));
    String before = tooltip(networkNode("oftc"));

    onEdt(() -> {
      dockable.ensureNode(new TargetRef("core", "#java{net:oftc}"));
      dockable.ensureNode(new TargetRef("core", "alice{net:oftc}"));
      return null;
    });

    assertEquals(List.of("Libera", "OFTC"), networkLabels());
    assertEquals(before, tooltip(networkNode("oftc")));
  }

  @Test
  void takesNameAndStateFromASyncAfterAConversationWasOpened() throws Exception {
    onEdt(() -> {
      dockable.ensureNode(new TargetRef("core", "#java{net:oftc}"));
      return null;
    });
    assertEquals(List.of("Oftc"), networkLabels());

    dockable.syncQuasselNetworks("core", List.of(OFTC));

    assertEquals(List.of("OFTC"), networkLabels());
    assertTrue(tooltip(networkNode("oftc")).contains("disconnected"));
  }

  @Test
  void showsTheProvidedTooltip() throws Exception {
    List<String> asked = new ArrayList<>();
    dockable.setQuasselNetworkTooltipProvider((serverId, token) -> {
      asked.add(serverId + "/" + token);
      return "  Lag 20 ms ";
    });
    dockable.syncQuasselNetworks("core", List.of(LIBERA));

    assertEquals("Lag 20 ms", tooltip(networkNode("libera")));
    assertEquals(List.of("core/libera"), asked);
  }

  @Test
  void fallsBackToTheStandardTooltip() throws Exception {
    dockable.syncQuasselNetworks("core", List.of(LIBERA));
    String standard = tooltip(networkNode("libera"));
    assertTrue(standard.contains("Libera"), standard);

    dockable.setQuasselNetworkTooltipProvider((serverId, token) -> null);
    assertEquals(standard, tooltip(networkNode("libera")));

    dockable.setQuasselNetworkTooltipProvider((serverId, token) -> "Lag 20 ms");
    dockable.setQuasselNetworkTooltipProvider(null);
    assertEquals(standard, tooltip(networkNode("libera")));
  }

  private void setConnected() throws Exception {
    onEdt(() -> {
      dockable.setServerConnectionState("core", ConnectionState.CONNECTED);
      return null;
    });
  }

  private void updateCatalog(List<ServerEntry> entries) throws Exception {
    catalogUpdates.onNext(entries);
    onEdt(() -> null);
  }

  private List<String> networkLabels() throws Exception {
    return labelsOf(nodes());
  }

  private static List<String> labelsOf(List<DefaultMutableTreeNode> nodes) {
    return nodes.stream()
        .map(DefaultMutableTreeNode::getUserObject)
        .filter(ServerTreeQuasselNetworkNodeData.class::isInstance)
        .map(Object::toString)
        .toList();
  }

  private DefaultMutableTreeNode networkNode(String token) throws Exception {
    return nodes().stream()
        .filter(node ->
            node.getUserObject() instanceof ServerTreeQuasselNetworkNodeData data
                && token.equals(data.networkToken()))
        .findFirst()
        .orElseThrow();
  }

  private String tooltip(DefaultMutableTreeNode node) throws Exception {
    return onEdt(() -> {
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
    return onEdt(this::allNodes);
  }

  private List<DefaultMutableTreeNode> allNodes() {
    DefaultMutableTreeNode root = (DefaultMutableTreeNode) tree(dockable).getModel().getRoot();
    return Collections.list(root.preorderEnumeration()).stream()
        .map(DefaultMutableTreeNode.class::cast)
        .toList();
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

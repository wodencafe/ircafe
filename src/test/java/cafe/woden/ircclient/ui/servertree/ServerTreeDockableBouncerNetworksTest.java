package cafe.woden.ircclient.ui.servertree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.ConnectionState;
import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.config.IrcPropertiesTestFixtures;
import cafe.woden.ircclient.config.api.ServerEntry;
import cafe.woden.ircclient.config.servers.ServerCatalog;
import cafe.woden.ircclient.irc.soju.SojuAutoConnectStore;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.controls.ConnectButton;
import cafe.woden.ircclient.ui.controls.DisconnectButton;
import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeData;
import io.reactivex.rxjava3.processors.PublishProcessor;
import io.reactivex.rxjava3.subscribers.TestSubscriber;
import java.awt.Component;
import java.awt.Container;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.event.TreeModelEvent;
import javax.swing.event.TreeModelListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;

/** Shows discovered bouncer networks in a real tree as the server catalog changes. */
class ServerTreeDockableBouncerNetworksTest {

  private static final ServerEntry WORK =
      ServerEntry.persistent(IrcPropertiesTestFixtures.server("work"));
  private static final ServerEntry HOME =
      ServerEntry.persistent(IrcPropertiesTestFixtures.server("home"));

  private final Set<String> autoConnectNetworks = new HashSet<>();
  private final PublishProcessor<Map<String, Map<String, Boolean>>> autoConnectUpdates =
      PublishProcessor.create();
  private final PublishProcessor<List<ServerEntry>> catalogUpdates = PublishProcessor.create();
  private final SojuAutoConnectStore autoConnect = mock(SojuAutoConnectStore.class);
  private ServerTreeDockable dockable;

  @BeforeEach
  void openTree() throws Exception {
    ServerCatalog catalog = mock(ServerCatalog.class);
    when(catalog.entries()).thenReturn(List.of(WORK, HOME));
    when(catalog.updates()).thenReturn(catalogUpdates);
    when(autoConnect.updates()).thenReturn(autoConnectUpdates);
    when(autoConnect.isEnabled(any(), any()))
        .thenAnswer(call -> autoConnectNetworks.contains(networkKey(call)));
    doAnswer(
            call -> {
              if (call.<Boolean>getArgument(2)) autoConnectNetworks.add(networkKey(call));
              else autoConnectNetworks.remove(networkKey(call));
              return null;
            })
        .when(autoConnect)
        .setEnabled(any(), any(), anyBoolean());
    SwingUtilities.invokeAndWait(() ->
        dockable =
            ServerTreeDockableTestSupport.newDockable(
                catalog,
                null,
                null,
                autoConnect,
                null,
                new ConnectButton(),
                new DisconnectButton(),
                null,
                null,
                null,
                null));
  }

  @AfterEach
  void closeTree() throws Exception {
    SwingUtilities.invokeAndWait(dockable::shutdown);
  }

  @Test
  void groupsNetworksUnderTheirBouncerUntilTheyAreGone() throws Exception {
    String group =
        ServerTreeBouncerBackends.defaultNetworksGroupLabel(ServerTreeBouncerBackends.SOJU);
    assertEquals("Server", statusLabel("work"));

    update(WORK, HOME, network("soju:work:libera", null), network("soju:work:oftc", null));

    assertEquals(List.of("work", group), parentsOf("soju:work:libera"));
    assertEquals(List.of("work", group), parentsOf("soju:work:oftc"));
    assertEquals("Bouncer Control", statusLabel("work"));
    assertEquals("Server", statusLabel("home"));

    update(WORK, HOME, network("soju:work:oftc", null));
    assertEquals(1, groupCount(group));
    assertEquals("Bouncer Control", statusLabel("work"));

    update(WORK, HOME);
    assertEquals(0, groupCount(group));
    assertEquals("Server", statusLabel("work"));
  }

  @Test
  void keepsDifferentBouncerTypesApart() throws Exception {
    update(
        WORK,
        HOME,
        network("soju:work:libera", null),
        network("znc:home:libera", null),
        network("bouncer:work:oftc", null));

    assertEquals(
        List.of(
            "work",
            ServerTreeBouncerBackends.defaultNetworksGroupLabel(ServerTreeBouncerBackends.SOJU)),
        parentsOf("soju:work:libera"));
    assertEquals(
        List.of(
            "home",
            ServerTreeBouncerBackends.defaultNetworksGroupLabel(ServerTreeBouncerBackends.ZNC)),
        parentsOf("znc:home:libera"));
    assertEquals(
        List.of(
            "work",
            ServerTreeBouncerBackends.defaultNetworksGroupLabel(ServerTreeBouncerBackends.GENERIC)),
        parentsOf("bouncer:work:oftc"));
    assertEquals("Bouncer Control", statusLabel("work"));
    assertEquals("Bouncer Control", statusLabel("home"));
  }

  @Test
  void prefersTheKnownBouncerOverTheOneInTheServerId() throws Exception {
    autoConnectNetworks.add("home/libera");

    update(WORK, HOME, network("soju:work:libera", "home"));

    assertEquals("home", parentsOf("soju:work:libera").getFirst());
    assertEquals("Bouncer Control", statusLabel("home"));
    assertEquals("Server", statusLabel("work"));
    assertEquals("libera (auto)", shownText("soju:work:libera"));
  }

  @Test
  void showsNetworksOnceTheirBouncerIsAdded() throws Exception {
    String group =
        ServerTreeBouncerBackends.defaultNetworksGroupLabel(ServerTreeBouncerBackends.SOJU);
    ServerEntry libera = network("soju:work:libera", null);
    ServerEntry oftc = network("soju:work:oftc", null);

    update(HOME, libera, oftc);
    assertEquals(List.of("home"), servers());

    update(WORK, HOME, libera, oftc);
    assertEquals(List.of("work", group), parentsOf("soju:work:libera"));
    assertEquals(List.of("work", group), parentsOf("soju:work:oftc"));
    assertEquals(1, groupCount(group));
  }

  @Test
  void showsANetworkWithoutAKnownBouncerLikeAnyServer() throws Exception {
    update(WORK, HOME, network("soju:libera", null));

    assertEquals("IRC", parentOf("soju:libera"));
    assertEquals("IRC", parentOf("work"));
    assertEquals("Server", statusLabel("work"));
  }

  @Test
  void removesABouncerTogetherWithItsNetworks() throws Exception {
    update(WORK, HOME, network("soju:work:libera", null));

    update(HOME);
    assertEquals(List.of("home"), servers());

    update(WORK, HOME);
    assertEquals("Server", statusLabel("work"));
  }

  @Test
  void showsNetworksAgainWhenTheirBouncerIsAddedBack() throws Exception {
    ServerEntry libera = network("soju:work:libera", null);
    ServerEntry oftc = network("soju:work:oftc", null);
    String group =
        ServerTreeBouncerBackends.defaultNetworksGroupLabel(ServerTreeBouncerBackends.SOJU);
    TargetRef channel = new TargetRef("soju:work:libera", "#cat");
    update(WORK, HOME, libera);
    SwingUtilities.invokeAndWait(() -> dockable.ensureNode(channel));

    update(HOME, libera);
    assertEquals(List.of("home"), servers());

    update(WORK, HOME, libera);
    assertEquals(List.of("work", group), parentsOf("soju:work:libera"));
    assertEquals("Bouncer Control", statusLabel("work"));
    assertTrue(
        nodes().stream()
            .anyMatch(node ->
                node.getUserObject() instanceof ServerTreeNodeData data
                    && channel.equals(data.ref)));

    update(WORK, HOME, libera, oftc);
    assertEquals(List.of("work", group), parentsOf("soju:work:oftc"));
    assertEquals(1, groupCount(group));

    update(WORK, HOME);
    assertEquals(0, groupCount(group));
  }

  @Test
  void leavesANetworkThatIsHiddenWithItsBouncer() throws Exception {
    ServerEntry libera = network("soju:work:libera", null);
    TargetRef channel = new TargetRef("soju:work:libera", "#cat");
    update(WORK, HOME, libera);
    SwingUtilities.invokeAndWait(() -> {
      dockable.ensureNode(channel);
      dockable.selectTarget(channel);
    });

    update(HOME, libera);
    assertEquals(new TargetRef("home", "status"), selectedTarget());

    SwingUtilities.invokeAndWait(() -> tree(dockable).clearSelection());
    update(libera);
    assertEquals("IRC", selectedNode().getUserObject());

    update(WORK, libera);
    assertTrue(Set.of("work", "soju:work:libera").contains(selectedTarget().serverId()));
  }

  @Test
  void turnsAutoConnectOnAndOffFromTheMenu() throws Exception {
    update(WORK, HOME, network("soju:work:libera", null));
    assertFalse(autoConnectItem("soju:work:libera").isSelected());

    clickAutoConnect("soju:work:libera");
    assertEquals(Set.of("work/libera"), autoConnectNetworks);
    assertEquals("libera (auto)", shownText("soju:work:libera"));
    assertTrue(autoConnectItem("soju:work:libera").isSelected());
    assertEquals(
        "Auto-connect \"libera\" next time", autoConnectItem("soju:work:libera").getText());

    clickAutoConnect("soju:work:libera");
    assertEquals(Set.of(), autoConnectNetworks);
    assertEquals("libera", shownText("soju:work:libera"));
  }

  @Test
  void showsTheNewNameOfARenamedNetwork() throws Exception {
    String id = "soju:work:libera";
    update(WORK, HOME, network(id, null), network("soju:work:oftc", null));
    assertEquals("libera", shownText(id));
    List<Object> redrawn = recordRedrawn();

    update(WORK, HOME, network(id, null, "me/chat@ircafe"), network("soju:work:oftc", null));
    assertEquals("chat", shownText(id));
    assertEquals(List.of(id), redrawn);

    update(WORK, HOME, network(id, null, "me"), network("soju:work:oftc", null));
    assertEquals(id, shownText(id));
    assertEquals(List.of(id, id), redrawn);
  }

  @Test
  void redrawsNetworksWhenAutoConnectChangesElsewhere() throws Exception {
    update(WORK, HOME, network("soju:work:libera", null), network("znc:home:oftc", null));
    List<Object> redrawn = recordRedrawn();

    autoConnectUpdates.onNext(Map.of());
    SwingUtilities.invokeAndWait(() -> {});

    assertEquals(List.of("soju:work:libera"), redrawn);
  }

  @Test
  void offersToDetachChannelsOfConnectedBouncers() throws Exception {
    TargetRef onNetwork = new TargetRef("soju:work:libera", "#cats");
    TargetRef onBouncer = new TargetRef("work", "#dogs");
    TargetRef elsewhere = new TargetRef("home", "#birds");
    update(WORK, HOME, network("soju:work:libera", null));
    openChannels(onNetwork, onBouncer, elsewhere);
    assertEquals(List.of(), detachItems(onNetwork));

    connect("soju:work:libera", "work", "home");
    assertEquals(1, detachItems(onNetwork).size());
    assertEquals(1, detachItems(onBouncer).size());
    assertEquals(List.of(), detachItems(elsewhere));

    TestSubscriber<TargetRef> requests = dockable.bouncerDetachChannelRequests().test();
    JMenuItem detach = detachItems(onNetwork).getFirst();
    SwingUtilities.invokeAndWait(detach::doClick);
    requests.assertValue(onNetwork);
    requests.cancel();
  }

  @Test
  void offersToDetachChannelsOfServersThatActLikeABouncer() throws Exception {
    TargetRef onWork = new TargetRef("work", "#cats");
    TargetRef onHome = new TargetRef("home", "#birds");
    openChannels(onWork, onHome);
    connect("work", "home");

    capability("work", "server-time", "ACK", true);
    assertEquals(List.of(), detachItems(onWork));

    capability("work", "soju.im/bouncer-networks", "LS", false);
    capability("home", "ZNC.in/playback", "ACK", false);
    assertEquals(1, detachItems(onWork).size());
    assertEquals(1, detachItems(onHome).size());

    capability("work", "soju.im/bouncer-networks", "DEL", false);
    assertEquals(List.of(), detachItems(onWork));
  }

  private void openChannels(TargetRef... channels) throws Exception {
    SwingUtilities.invokeAndWait(() -> {
      for (TargetRef channel : channels) {
        dockable.ensureNode(channel);
        dockable.setChannelDisconnected(channel, false);
      }
    });
  }

  private void connect(String... serverIds) throws Exception {
    SwingUtilities.invokeAndWait(() -> {
      for (String serverId : serverIds) {
        dockable.setServerConnectionState(serverId, ConnectionState.CONNECTED);
      }
    });
  }

  private void capability(String serverId, String name, String subcommand, boolean enabled)
      throws Exception {
    SwingUtilities.invokeAndWait(
        () -> dockable.setServerIrcv3Capability(serverId, name, subcommand, enabled));
  }

  private List<JMenuItem> detachItems(TargetRef channel) throws Exception {
    String text =
        UiMessages.bundledDefaults().text("serverTree.targetMenu.detachBouncer", channel.target());
    AtomicReference<List<JMenuItem>> found = new AtomicReference<>();
    SwingUtilities.invokeAndWait(() ->
        found.set(
            Arrays.stream(menu(targetNode(channel)).getComponents())
                .filter(JMenuItem.class::isInstance)
                .map(JMenuItem.class::cast)
                .filter(item -> text.equals(item.getText()))
                .toList()));
    return found.get();
  }

  private DefaultMutableTreeNode targetNode(TargetRef ref) {
    return nodes().stream()
        .filter(
            node -> node.getUserObject() instanceof ServerTreeNodeData data && ref.equals(data.ref))
        .findFirst()
        .orElseThrow();
  }

  private static String networkKey(InvocationOnMock call) {
    return call.getArgument(0) + "/" + call.getArgument(1);
  }

  private JCheckBoxMenuItem autoConnectItem(String serverId) throws Exception {
    AtomicReference<JCheckBoxMenuItem> found = new AtomicReference<>();
    SwingUtilities.invokeAndWait(() ->
        found.set(
            Arrays.stream(menu(serverNode(serverId)).getComponents())
                .filter(JCheckBoxMenuItem.class::isInstance)
                .map(JCheckBoxMenuItem.class::cast)
                .filter(item -> item.getText().contains("next time"))
                .findFirst()
                .orElseThrow()));
    return found.get();
  }

  private void clickAutoConnect(String serverId) throws Exception {
    JCheckBoxMenuItem item = autoConnectItem(serverId);
    SwingUtilities.invokeAndWait(item::doClick);
  }

  @SuppressWarnings("unchecked")
  private JPopupMenu menu(DefaultMutableTreeNode node) {
    try {
      Field builder = ServerTreeDockable.class.getDeclaredField("contextMenuBuilder");
      builder.setAccessible(true);
      return ((Function<TreePath, JPopupMenu>) builder.get(dockable))
          .apply(new TreePath(node.getPath()));
    } catch (ReflectiveOperationException e) {
      throw new AssertionError(e);
    }
  }

  private record TreeModelHandler(Consumer<TreeModelEvent> changed) implements TreeModelListener {
    @Override
    public void treeNodesChanged(TreeModelEvent event) {
      changed.accept(event);
    }

    @Override
    public void treeNodesInserted(TreeModelEvent event) {}

    @Override
    public void treeNodesRemoved(TreeModelEvent event) {}

    @Override
    public void treeStructureChanged(TreeModelEvent event) {}
  }

  /** Returns a list that fills with the contents of the nodes redrawn from now on. */
  private List<Object> recordRedrawn() throws Exception {
    List<Object> redrawn = new ArrayList<>();
    SwingUtilities.invokeAndWait(() ->
        tree(dockable)
            .getModel()
            .addTreeModelListener(
                new TreeModelHandler(event -> {
                  for (Object child : event.getChildren()) {
                    redrawn.add(((DefaultMutableTreeNode) child).getUserObject());
                  }
                })));
    return redrawn;
  }

  private static ServerEntry network(String id, String originId) {
    return network(id, originId, "me/" + id.substring(id.lastIndexOf(':') + 1) + "@ircafe");
  }

  private static ServerEntry network(String id, String originId, String login) {
    IrcProperties.Server server = mock(IrcProperties.Server.class);
    when(server.id()).thenReturn(id);
    when(server.login()).thenReturn(login);
    return ServerEntry.ephemeral(server, originId);
  }

  private void update(ServerEntry... entries) throws Exception {
    catalogUpdates.onNext(List.of(entries));
    SwingUtilities.invokeAndWait(() -> {});
    SwingUtilities.invokeAndWait(() -> {});
  }

  /** Returns the bouncer and group that a network is shown under, outermost first. */
  private List<String> parentsOf(String serverId) {
    DefaultMutableTreeNode server = serverNode(serverId);
    DefaultMutableTreeNode group = (DefaultMutableTreeNode) server.getParent();
    DefaultMutableTreeNode bouncer = (DefaultMutableTreeNode) group.getParent();
    return List.of(bouncer.getUserObject().toString(), group.getUserObject().toString());
  }

  private String parentOf(String serverId) {
    return ((DefaultMutableTreeNode) serverNode(serverId).getParent()).getUserObject().toString();
  }

  private String statusLabel(String serverId) {
    TargetRef status = new TargetRef(serverId, "status");
    return nodes().stream()
        .map(DefaultMutableTreeNode::getUserObject)
        .filter(value -> value instanceof ServerTreeNodeData data && status.equals(data.ref))
        .map(value -> ((ServerTreeNodeData) value).label)
        .findFirst()
        .orElseThrow();
  }

  private TargetRef selectedTarget() {
    return ((ServerTreeNodeData) selectedNode().getUserObject()).ref;
  }

  /** Returns the selected node, which must be shown in the tree. */
  private DefaultMutableTreeNode selectedNode() {
    Object selected = tree(dockable).getLastSelectedPathComponent();
    return nodes().stream().filter(node -> node == selected).findFirst().orElseThrow();
  }

  private long groupCount(String label) {
    return nodes().stream().filter(node -> label.equals(node.getUserObject())).count();
  }

  private List<String> servers() {
    return nodes().stream()
        .map(DefaultMutableTreeNode::getUserObject)
        .filter(value -> value instanceof ServerTreeNodeData data && data.ref != null)
        .map(value -> ((ServerTreeNodeData) value).ref)
        .filter(TargetRef::isStatus)
        .map(TargetRef::serverId)
        .toList();
  }

  private String shownText(String serverId) throws Exception {
    List<String> text = new ArrayList<>();
    SwingUtilities.invokeAndWait(() -> {
      JTree tree = tree(dockable);
      Component cell =
          tree.getCellRenderer()
              .getTreeCellRendererComponent(
                  tree, serverNode(serverId), false, true, false, 0, false);
      text.add(((JLabel) cell).getText());
    });
    return text.getFirst();
  }

  private DefaultMutableTreeNode serverNode(String serverId) {
    return nodes().stream()
        .filter(node -> serverId.equals(node.getUserObject()))
        .findFirst()
        .orElseThrow();
  }

  private List<DefaultMutableTreeNode> nodes() {
    DefaultMutableTreeNode root = (DefaultMutableTreeNode) tree(dockable).getModel().getRoot();
    return Collections.list(root.preorderEnumeration()).stream()
        .map(DefaultMutableTreeNode.class::cast)
        .toList();
  }

  private static JTree tree(Container parent) {
    return Arrays.stream(parent.getComponents())
        .map(child ->
            child instanceof JTree tree
                ? tree
                : child instanceof Container container ? tree(container) : null)
        .filter(tree -> tree != null)
        .findFirst()
        .orElse(null);
  }
}

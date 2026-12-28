package cafe.woden.ircclient.ui.servertree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.config.IrcPropertiesTestFixtures;
import cafe.woden.ircclient.config.api.ServerEntry;
import cafe.woden.ircclient.config.servers.ServerCatalog;
import cafe.woden.ircclient.irc.soju.SojuAutoConnectStore;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.controls.ConnectButton;
import cafe.woden.ircclient.ui.controls.DisconnectButton;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeData;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.processors.PublishProcessor;
import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javax.swing.JLabel;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Shows discovered bouncer networks in a real tree as the server catalog changes. */
class ServerTreeDockableBouncerNetworksTest {

  private static final ServerEntry WORK =
      ServerEntry.persistent(IrcPropertiesTestFixtures.server("work"));
  private static final ServerEntry HOME =
      ServerEntry.persistent(IrcPropertiesTestFixtures.server("home"));

  private final PublishProcessor<List<ServerEntry>> catalogUpdates = PublishProcessor.create();
  private final SojuAutoConnectStore autoConnect = mock(SojuAutoConnectStore.class);
  private ServerTreeDockable dockable;

  @BeforeEach
  void openTree() throws Exception {
    ServerCatalog catalog = mock(ServerCatalog.class);
    when(catalog.entries()).thenReturn(List.of(WORK, HOME));
    when(catalog.updates()).thenReturn(catalogUpdates);
    when(autoConnect.updates()).thenReturn(Flowable.never());
    SwingUtilities.invokeAndWait(
        () ->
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
    when(autoConnect.isEnabled("home", "libera")).thenReturn(true);

    update(WORK, HOME, network("soju:work:libera", "home"));

    assertEquals("home", parentsOf("soju:work:libera").getFirst());
    assertEquals("Bouncer Control", statusLabel("home"));
    assertEquals("Server", statusLabel("work"));
    assertEquals("libera (auto)", shownText("soju:work:libera"));
  }

  @Test
  void removesABouncerTogetherWithItsNetworks() throws Exception {
    update(WORK, HOME, network("soju:work:libera", null));

    update(HOME);
    assertEquals(List.of("home"), servers());

    update(WORK, HOME);
    assertEquals("Server", statusLabel("work"));
  }

  private static ServerEntry network(String id, String originId) {
    IrcProperties.Server server = mock(IrcProperties.Server.class);
    when(server.id()).thenReturn(id);
    when(server.login()).thenReturn("me/" + id.substring(id.lastIndexOf(':') + 1) + "@ircafe");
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

  private String statusLabel(String serverId) {
    TargetRef status = new TargetRef(serverId, "status");
    return nodes().stream()
        .map(DefaultMutableTreeNode::getUserObject)
        .filter(value -> value instanceof ServerTreeNodeData data && status.equals(data.ref))
        .map(value -> ((ServerTreeNodeData) value).label)
        .findFirst()
        .orElseThrow();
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
    SwingUtilities.invokeAndWait(
        () -> {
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
        .map(
            child ->
                child instanceof JTree tree
                    ? tree
                    : child instanceof Container container ? tree(container) : null)
        .filter(tree -> tree != null)
        .findFirst()
        .orElse(null);
  }
}

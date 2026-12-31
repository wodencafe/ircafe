package cafe.woden.ircclient.ui.servertree.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.notifications.api.NotificationQueryPort;
import cafe.woden.ircclient.ui.servertree.ServerTreeBouncerBackends;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.tree.DefaultMutableTreeNode;
import org.junit.jupiter.api.Test;

class ServerTreeNodeBadgesTest {

  private static final TargetRef NOTIFICATIONS = TargetRef.notifications("libera");

  private final ServerTreeNodeData data = new ServerTreeNodeData(NOTIFICATIONS, "Notifications");
  private final DefaultMutableTreeNode notificationsNode = new DefaultMutableTreeNode(data);
  private final Map<String, DefaultMutableTreeNode> networks =
      Map.of(
          "soju:work:libera", new DefaultMutableTreeNode("soju network"),
          "znc:home:oftc", new DefaultMutableTreeNode("znc network"));
  private final List<DefaultMutableTreeNode> redrawn = new ArrayList<>();

  @Test
  void redrawsACountOnlyWhenItChanges() {
    NotificationQueryPort store = mock(NotificationQueryPort.class);
    when(store.count("libera")).thenReturn(3);
    ServerTreeNodeBadges badges = badges(store);

    badges.refreshNotificationCount("libera");
    badges.refreshNotificationCount("libera");
    badges.refreshNotificationCount("unknown");

    assertEquals(3, data.highlightUnread);
    assertEquals(List.of(notificationsNode), redrawn);
  }

  @Test
  void redrawsOnlyNetworksOfTheGivenBouncerType() {
    ServerTreeNodeBadges badges = badges(null);

    badges.refreshAutoConnect(ServerTreeBouncerBackends.ZNC);
    badges.refreshAutoConnect("unknown");

    assertEquals(List.of(networks.get("znc:home:oftc")), redrawn);
  }

  @Test
  void showsNoCountsWithoutANotificationStore() {
    badges(null).refreshNotificationCount("libera");

    assertEquals(0, data.highlightUnread);
    assertEquals(List.of(), redrawn);
  }

  private ServerTreeNodeBadges badges(NotificationQueryPort store) {
    return new ServerTreeNodeBadges(
        new ServerTreeNodeBadgeUpdater(),
        store,
        Set.copyOf(networks.keySet()),
        Map.of(NOTIFICATIONS, notificationsNode),
        redrawn::add,
        networks::get);
  }
}

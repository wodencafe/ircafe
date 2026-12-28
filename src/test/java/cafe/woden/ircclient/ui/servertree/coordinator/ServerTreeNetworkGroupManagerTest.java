package cafe.woden.ircclient.ui.servertree.coordinator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import cafe.woden.ircclient.ui.servertree.ServerTreeBouncerBackends;
import javax.swing.tree.DefaultMutableTreeNode;
import org.junit.jupiter.api.Test;

class ServerTreeNetworkGroupManagerTest {

  @Test
  void getOrCreateNetworksGroupNodeInsertsBeforePrivateMessagesAndReusesGroup() {
    DefaultMutableTreeNode serverNode = new DefaultMutableTreeNode("server");
    DefaultMutableTreeNode statusNode = new DefaultMutableTreeNode("status");
    DefaultMutableTreeNode privateMessagesNode = new DefaultMutableTreeNode("privateMessages");
    serverNode.add(statusNode);
    serverNode.add(privateMessagesNode);

    ServerTreeNetworkGroupManager.Context context =
        ServerTreeNetworkGroupManager.context(
            serverId -> "origin".equals(serverId) ? serverNode : null,
            serverId -> "origin".equals(serverId) ? privateMessagesNode : null);

    ServerTreeNetworkGroupManager manager = new ServerTreeNetworkGroupManager();

    DefaultMutableTreeNode group =
        manager.getOrCreateNetworksGroupNode(context, ServerTreeBouncerBackends.SOJU, "origin");

    assertSame(
        group,
        manager.getOrCreateNetworksGroupNode(context, ServerTreeBouncerBackends.SOJU, "origin"));
    assertEquals(1, serverNode.getIndex(group));
    assertEquals(2, serverNode.getIndex(privateMessagesNode));
    assertEquals(
        ServerTreeBouncerBackends.SOJU, manager.backendIdForNetworksGroupNode(context, group));
    assertNull(manager.backendIdForNetworksGroupNode(context, statusNode));
  }

  @Test
  void removeEmptyGroupIfNeededRemovesGroupNodeAndRegistryEntry() {
    DefaultMutableTreeNode serverNode = new DefaultMutableTreeNode("server");
    DefaultMutableTreeNode privateMessagesNode = new DefaultMutableTreeNode("privateMessages");
    serverNode.add(privateMessagesNode);

    ServerTreeNetworkGroupManager.Context context =
        ServerTreeNetworkGroupManager.context(
            serverId -> "origin".equals(serverId) ? serverNode : null,
            serverId -> "origin".equals(serverId) ? privateMessagesNode : null);

    ServerTreeNetworkGroupManager manager = new ServerTreeNetworkGroupManager();
    DefaultMutableTreeNode group =
        manager.getOrCreateNetworksGroupNode(context, ServerTreeBouncerBackends.GENERIC, "origin");

    manager.removeEmptyGroupIfNeeded(context, group);

    assertEquals(-1, serverNode.getIndex(group));
    assertNotSame(
        group,
        manager.getOrCreateNetworksGroupNode(context, ServerTreeBouncerBackends.GENERIC, "origin"));
  }

  @Test
  void parseOriginFromCompoundServerIdReturnsNullForInvalidInputs() {
    assertEquals(
        "origin",
        ServerTreeNetworkGroupManager.parseOriginFromCompoundServerId(
            "soju:origin:network", "soju:"));
    assertNull(ServerTreeNetworkGroupManager.parseOriginFromCompoundServerId("", "soju:"));
    assertNull(
        ServerTreeNetworkGroupManager.parseOriginFromCompoundServerId("soju::network", "soju:"));
  }
}

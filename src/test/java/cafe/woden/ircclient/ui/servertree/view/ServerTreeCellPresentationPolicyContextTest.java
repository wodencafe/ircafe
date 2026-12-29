package cafe.woden.ircclient.ui.servertree.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cafe.woden.ircclient.app.api.ConnectionState;
import cafe.woden.ircclient.model.TargetRef;
import javax.swing.tree.DefaultMutableTreeNode;
import org.junit.jupiter.api.Test;

class ServerTreeCellPresentationPolicyContextTest {

  @Test
  void contextDelegatesCellRendererLookups() {
    TargetRef ref = new TargetRef("libera", "#ircafe");
    DefaultMutableTreeNode node = new DefaultMutableTreeNode("node");
    ServerTreeCellPresentationPolicy.Context context =
        ServerTreeCellPresentationPolicy.context(
            () -> ServerTreeDisplaySettings.DEFAULTS,
            value -> value == ref,
            value -> value == ref,
            value -> true,
            value -> false,
            () -> true,
            value -> true,
            value -> value == node,
            value -> false,
            value -> false,
            value -> true,
            serverId -> "Server " + serverId,
            serverId -> "temp".equals(serverId),
            serverId -> ConnectionState.CONNECTED,
            value -> value == node,
            value -> false,
            value -> true,
            value -> value == node ? "znc" : "",
            value -> value == node,
            value -> false);

    assertSame(ServerTreeDisplaySettings.DEFAULTS, context.displaySettings());
    assertTrue(context.isPrivateMessageTarget(ref));
    assertTrue(context.isPrivateMessageOnline(ref));
    assertTrue(context.isChannelPinned(ref));
    assertFalse(context.isChannelMuted(ref));
    assertTrue(context.isApplicationJfrActive());
    assertTrue(context.isInterceptorEnabled(ref));
    assertTrue(context.isMonitorGroupNode(node));
    assertFalse(context.isInterceptorsGroupNode(node));
    assertFalse(context.isOtherGroupNode(node));
    assertTrue(context.isServerNode(node));
    assertEquals("Server libera", context.serverNodeDisplayLabel("libera"));
    assertTrue(context.isEphemeralServer("temp"));
    assertEquals(ConnectionState.CONNECTED, context.connectionStateForServer("libera"));
    assertTrue(context.isIrcRootNode(node));
    assertFalse(context.isApplicationRootNode(node));
    assertTrue(context.isPrivateMessagesGroupNode(node));
    assertEquals("znc", context.backendIdForNetworksGroupNode(node));
    assertTrue(context.isQuasselNetworkNode(node));
    assertFalse(context.isQuasselEmptyStateNode(node));
  }
}

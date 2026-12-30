package cafe.woden.ircclient.ui.servertree.coordinator;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.model.TargetRef;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

class ServerTreeChannelInteractionApiTest {

  private static final TargetRef CHANNEL = new TargetRef("libera", "#ircafe");

  private final ServerTreeChannels channels = mock(ServerTreeChannels.class);
  private final ServerTreeChannelDisconnectStateManager disconnectStateManager =
      mock(ServerTreeChannelDisconnectStateManager.class);
  private final ServerTreeUnreadStateCoordinator unreadStateCoordinator =
      mock(ServerTreeUnreadStateCoordinator.class);
  private final ServerTreeTypingActivityManager typingActivityManager =
      mock(ServerTreeTypingActivityManager.class);
  private final ServerTreeChannelInteractionApi api =
      new ServerTreeChannelInteractionApi(
          channels, disconnectStateManager, unreadStateCoordinator, typingActivityManager);

  @Test
  void delegatesDisconnectUnreadAndTypingState() {
    when(disconnectStateManager.isChannelDisconnected(CHANNEL)).thenReturn(true);

    assertTrue(api.isChannelDisconnected(CHANNEL));
    api.setChannelDisconnected(CHANNEL, true, "test");
    api.clearChannelDisconnectedWarning(CHANNEL);
    api.markUnread(CHANNEL);
    api.markHighlight(CHANNEL);
    api.clearUnread(CHANNEL);
    api.markTypingActivity(CHANNEL, "active");

    verify(disconnectStateManager).setChannelDisconnected(CHANNEL, true, "test");
    verify(disconnectStateManager).clearChannelDisconnectedWarning(CHANNEL);
    verify(unreadStateCoordinator).markUnread(CHANNEL);
    verify(unreadStateCoordinator).markHighlight(CHANNEL);
    verify(unreadStateCoordinator).clearUnread(CHANNEL);
    verify(typingActivityManager).markTypingActivity(CHANNEL, "active");
  }

  @Test
  void remembersMutedBeforeUpdatingUnreadCounts() {
    api.setChannelMuted(CHANNEL, true);

    InOrder order = inOrder(channels, unreadStateCoordinator);
    order.verify(channels).setMuted(CHANNEL, true);
    order.verify(unreadStateCoordinator).onChannelMutedStateChanged(CHANNEL, true);
  }
}

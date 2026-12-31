package cafe.woden.ircclient.ui.servertree.coordinator;

import cafe.woden.ircclient.model.TargetRef;
import java.util.Objects;

/** Changes what the tree shows for a channel: disconnected, muted, unread and typing. */
public final class ServerTreeChannelInteractionApi {
  private final ServerTreeChannels channels;
  private final ServerTreeChannelDisconnectStateManager channelDisconnectStateManager;
  private final ServerTreeUnreadStateCoordinator unreadStateCoordinator;
  private final ServerTreeTypingActivityManager typingActivityManager;

  public ServerTreeChannelInteractionApi(
      ServerTreeChannels channels,
      ServerTreeChannelDisconnectStateManager channelDisconnectStateManager,
      ServerTreeUnreadStateCoordinator unreadStateCoordinator,
      ServerTreeTypingActivityManager typingActivityManager) {
    this.channels = Objects.requireNonNull(channels, "channels");
    this.channelDisconnectStateManager =
        Objects.requireNonNull(channelDisconnectStateManager, "channelDisconnectStateManager");
    this.unreadStateCoordinator =
        Objects.requireNonNull(unreadStateCoordinator, "unreadStateCoordinator");
    this.typingActivityManager =
        Objects.requireNonNull(typingActivityManager, "typingActivityManager");
  }

  public void setChannelDisconnected(TargetRef ref, boolean disconnected, String warningReason) {
    channelDisconnectStateManager.setChannelDisconnected(ref, disconnected, warningReason);
  }

  public void clearChannelDisconnectedWarning(TargetRef ref) {
    channelDisconnectStateManager.clearChannelDisconnectedWarning(ref);
  }

  public boolean isChannelDisconnected(TargetRef ref) {
    return channelDisconnectStateManager.isChannelDisconnected(ref);
  }

  public void setChannelMuted(TargetRef ref, boolean muted) {
    channels.setMuted(ref, muted);
    unreadStateCoordinator.onChannelMutedStateChanged(ref, muted);
  }

  public void markUnread(TargetRef ref) {
    unreadStateCoordinator.markUnread(ref);
  }

  public void markHighlight(TargetRef ref) {
    unreadStateCoordinator.markHighlight(ref);
  }

  public void clearUnread(TargetRef ref) {
    unreadStateCoordinator.clearUnread(ref);
  }

  public void markTypingActivity(TargetRef ref, String state) {
    typingActivityManager.markTypingActivity(ref, state);
  }
}

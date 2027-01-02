package cafe.woden.ircclient.ui.servertree.coordinator;

import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.servertree.ServerTreeDockable;
import cafe.woden.ircclient.ui.servertree.query.ServerTreeChannelQueryService;
import cafe.woden.ircclient.ui.servertree.query.ServerTreeTargetSnapshotProvider;
import cafe.woden.ircclient.ui.servertree.request.ServerTreeRequestEmitter;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.function.Function;
import javax.swing.tree.DefaultMutableTreeNode;

/** The channels of one tree: their order, their settings, and requests to join or leave them. */
public final class ServerTreeChannels {

  private final ServerTreeChannelQueryService queryService;
  private final ServerTreeChannelQueryService.Context queryContext;
  private final ServerTreeChannelTargetOperations operations;
  private final ServerTreeChannelTargetOperations.Context operationsContext;

  public ServerTreeChannels(
      ServerTreeChannelQueryService queryService,
      ServerTreeChannelTargetOperations operations,
      Map<TargetRef, DefaultMutableTreeNode> leaves,
      DefaultMutableTreeNode root,
      ServerTreeChannelStateCoordinator channelStateCoordinator,
      ServerTreeRequestEmitter requestEmitter,
      Function<String, String> normalizeServerId) {
    this.queryService = Objects.requireNonNull(queryService, "queryService");
    this.queryContext =
        ServerTreeChannelQueryService.context(
            ServerTreeTargetSnapshotProvider.context(leaves, root),
            channelStateCoordinator,
            normalizeServerId);
    this.operations = Objects.requireNonNull(operations, "operations");
    this.operationsContext =
        ServerTreeChannelTargetOperations.context(channelStateCoordinator, requestEmitter);
  }

  /** Returns the names of the server's open channels. Safe to call from any thread. */
  public List<String> openChannels(String serverId) {
    return queryService.openChannelsForServer(queryContext, serverId);
  }

  public List<ServerTreeDockable.ManagedChannelEntry> managedChannels(String serverId) {
    return queryService.managedChannelsForServer(queryContext, serverId);
  }

  public ServerTreeDockable.ChannelSortMode sortMode(String serverId) {
    return queryService.channelSortModeForServer(queryContext, serverId);
  }

  public void setSortMode(String serverId, ServerTreeDockable.ChannelSortMode mode) {
    queryService.setChannelSortModeForServer(queryContext, serverId, mode);
  }

  public void setCustomOrder(String serverId, List<String> channels) {
    queryService.setChannelCustomOrderForServer(queryContext, serverId, channels);
  }

  public void setCanEditModes(BiPredicate<String, String> canEditModes) {
    operations.setCanEditChannelModes(operationsContext, canEditModes);
  }

  public boolean canEditModes(TargetRef ref) {
    return operations.canEditChannelModesForTarget(operationsContext, ref);
  }

  public boolean isAutoReattach(TargetRef ref) {
    return operations.isChannelAutoReattach(operationsContext, ref);
  }

  public void setAutoReattach(TargetRef ref, boolean autoReattach) {
    operations.setChannelAutoReattach(operationsContext, ref, autoReattach);
  }

  public boolean isPinned(TargetRef ref) {
    return operations.isChannelPinned(operationsContext, ref);
  }

  public void setPinned(TargetRef ref, boolean pinned) {
    operations.setChannelPinned(operationsContext, ref, pinned);
  }

  public boolean isMuted(TargetRef ref) {
    return operations.isChannelMuted(operationsContext, ref);
  }

  /** Remembers the setting only; the caller clears the unread counts of a muted channel. */
  public void setMuted(TargetRef ref, boolean muted) {
    operations.setChannelMuted(operationsContext, ref, muted);
  }

  public void requestJoin(TargetRef ref) {
    operations.requestJoinChannel(operationsContext, ref);
  }

  public void requestDisconnect(TargetRef ref) {
    operations.requestDisconnectChannel(operationsContext, ref);
  }

  public void requestClose(TargetRef ref) {
    operations.requestCloseChannel(operationsContext, ref);
  }
}

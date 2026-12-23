package cafe.woden.ircclient.ui.channellist;

import java.util.List;

/**
 * What {@link ChannelListPanel} asks its owner to do or look up.
 *
 * <p>The methods without a server id apply to the server the panel is showing.
 */
public interface ChannelListActions {

  void joinChannel(String channel);

  /** Requests the full server channel list. */
  void runList();

  /** Runs a specific list command, such as an ALIS search or a Matrix room query. */
  void runListCommand(String command);

  void addChannel(String channel);

  void reconnectChannel(String channel);

  void disconnectChannel(String channel);

  void closeChannel(String channel);

  void setAutoReattach(String channel, boolean autoReattach);

  void setSortMode(ChannelListPanel.ManagedSortMode mode);

  void setCustomOrder(List<String> channels);

  void managedChannelSelected(String channel);

  String topic(String serverId, String channel);

  ChannelListPanel.BanListSnapshot banList(String serverId, String channel);

  void refreshBanList(String serverId, String channel);

  void refreshChannelModes(String serverId, String channel);

  void setChannelModes(String serverId, String channel, String modeSpec);
}

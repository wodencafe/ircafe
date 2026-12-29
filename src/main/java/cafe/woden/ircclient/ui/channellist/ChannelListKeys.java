package cafe.woden.ircclient.ui.channellist;

import java.util.Objects;

/** Cleans up the server ids and channel names that channel list data is looked up by. */
final class ChannelListKeys {

  private ChannelListKeys() {}

  static String normalizeServerId(String serverId) {
    return Objects.toString(serverId, "").trim();
  }

  /** Returns the trimmed channel name, or an empty string if it does not name a channel. */
  static String normalizeChannel(String channel) {
    String c = Objects.toString(channel, "").trim();
    if (c.isEmpty()) return "";
    return (c.startsWith("#") || c.startsWith("&")) ? c : "";
  }
}

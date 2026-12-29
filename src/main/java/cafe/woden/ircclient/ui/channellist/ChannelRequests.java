package cafe.woden.ircclient.ui.channellist;

import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.function.Supplier;

/** Asks the panel's owner about one channel, treating a missing or failing owner as no answer. */
final class ChannelRequests {

  private final Supplier<ChannelListActions> actions;
  private final BiPredicate<String, String> canEditModes;

  ChannelRequests(Supplier<ChannelListActions> actions, BiPredicate<String, String> canEditModes) {
    this.actions = Objects.requireNonNull(actions, "actions");
    this.canEditModes = Objects.requireNonNull(canEditModes, "canEditModes");
  }

  boolean isAvailable() {
    return actions.get() != null;
  }

  /** Returns the channel's topic, or an empty string if it is not known. */
  String topic(String serverId, String channel) {
    ChannelListActions owner = actions.get();
    if (owner == null) return "";
    try {
      return Objects.toString(owner.topic(serverId, channel), "").trim();
    } catch (Exception ignored) {
      return "";
    }
  }

  /** Returns the channel's ban list, or {@code null} if it could not be read. */
  ChannelListPanel.BanListSnapshot banList(String serverId, String channel) {
    ChannelListActions owner = actions.get();
    if (owner == null) return null;
    try {
      ChannelListPanel.BanListSnapshot snapshot = owner.banList(serverId, channel);
      return snapshot == null ? ChannelListPanel.BanListSnapshot.empty() : snapshot;
    } catch (Exception ignored) {
      return null;
    }
  }

  /** Returns whether the refresh was requested. */
  boolean refreshBanList(String serverId, String channel) {
    ChannelListActions owner = actions.get();
    if (owner == null) return false;
    try {
      owner.refreshBanList(serverId, channel);
      return true;
    } catch (Exception ignored) {
      return false;
    }
  }

  void refreshModes(String serverId, String channel) {
    ChannelListActions owner = actions.get();
    if (owner == null) return;
    try {
      owner.refreshChannelModes(serverId, channel);
    } catch (Exception ignored) {
      // The list keeps showing the modes it already has.
    }
  }

  void setModes(String serverId, String channel, String modeSpec) {
    ChannelListActions owner = actions.get();
    if (owner == null) return;
    try {
      owner.setChannelModes(serverId, channel, modeSpec);
    } catch (Exception ignored) {
      // The list keeps showing the modes it already has.
    }
  }

  boolean canEditModes(String serverId, String channel) {
    try {
      return canEditModes.test(serverId, channel);
    } catch (Exception ignored) {
      return false;
    }
  }
}

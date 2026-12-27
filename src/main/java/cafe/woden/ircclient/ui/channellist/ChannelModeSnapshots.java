package cafe.woden.ircclient.ui.channellist;

import static cafe.woden.ircclient.ui.channellist.ChannelListKeys.normalizeChannel;
import static cafe.woden.ircclient.ui.channellist.ChannelListKeys.normalizeServerId;

import cafe.woden.ircclient.state.api.ModeVocabulary;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/** The latest modes reported for each channel, and how to describe them to the user. */
final class ChannelModeSnapshots {

  private record Snapshot(String rawModes, String friendlySummary) {}

  private final ChannelModeSummaryFormatter formatter;
  private final Map<String, Map<String, Snapshot>> byServer = new HashMap<>();
  private volatile Function<String, ModeVocabulary> vocabularyProvider =
      server -> ModeVocabulary.fallback();

  ChannelModeSnapshots(ChannelModeSummaryFormatter formatter) {
    this.formatter = Objects.requireNonNull(formatter, "formatter");
  }

  void setVocabularyProvider(Function<String, ModeVocabulary> vocabularyProvider) {
    this.vocabularyProvider =
        vocabularyProvider == null ? server -> ModeVocabulary.fallback() : vocabularyProvider;
  }

  /** Remembers a channel's modes, or forgets them if both values are blank. */
  void put(String serverId, String channel, String rawModes, String friendlySummary) {
    String sid = normalizeServerId(serverId);
    String key = channelKey(channel);
    if (sid.isEmpty() || key.isEmpty()) return;

    String raw = Objects.toString(rawModes, "").trim();
    String summary = Objects.toString(friendlySummary, "").trim();
    if (!raw.isEmpty() || !summary.isEmpty()) {
      byServer.computeIfAbsent(sid, __ -> new HashMap<>()).put(key, new Snapshot(raw, summary));
      return;
    }

    Map<String, Snapshot> byChannel = byServer.get(sid);
    if (byChannel == null) return;
    byChannel.remove(key);
    if (byChannel.isEmpty()) byServer.remove(sid);
  }

  /** Returns the channel's raw modes, or an empty string if none are known. */
  String rawModes(String serverId, String channel) {
    Snapshot snapshot = find(serverId, channel);
    return snapshot == null ? "" : snapshot.rawModes();
  }

  /** Returns the channel's raw modes, then {@code fallbackModes}, then an "unknown" label. */
  String rawModesOr(String serverId, String channel, String fallbackModes) {
    String raw = rawModes(serverId, channel);
    if (!raw.isEmpty()) return raw;
    String fallback = Objects.toString(fallbackModes, "").trim();
    if (fallback.isEmpty() || "(unknown)".equalsIgnoreCase(fallback)) return "(Unknown)";
    return fallback;
  }

  /** Returns the summary reported with the channel's modes, or describes {@code fallbackModes}. */
  String summary(String serverId, String channel, String fallbackModes) {
    Snapshot snapshot = find(serverId, channel);
    if (snapshot != null && !snapshot.friendlySummary().isEmpty()) {
      return snapshot.friendlySummary();
    }
    return describe(serverId, fallbackModes);
  }

  /** Describes raw modes using the mode letters that the server advertised. */
  String describe(String serverId, String rawModes) {
    return formatter.format(vocabularyFor(serverId), rawModes);
  }

  private Snapshot find(String serverId, String channel) {
    Map<String, Snapshot> byChannel = byServer.get(normalizeServerId(serverId));
    return byChannel == null ? null : byChannel.get(channelKey(channel));
  }

  private ModeVocabulary vocabularyFor(String serverId) {
    try {
      ModeVocabulary vocabulary = vocabularyProvider.apply(normalizeServerId(serverId));
      return vocabulary == null ? ModeVocabulary.fallback() : vocabulary;
    } catch (Exception ignored) {
      return ModeVocabulary.fallback();
    }
  }

  private static String channelKey(String channel) {
    return normalizeChannel(channel).toLowerCase(Locale.ROOT);
  }
}

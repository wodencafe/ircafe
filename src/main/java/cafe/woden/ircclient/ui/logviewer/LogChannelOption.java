package cafe.woden.ircclient.ui.logviewer;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * A channel the log viewer can filter by.
 *
 * @param open whether the channel is open now
 * @param fromLog whether the log has messages from it
 */
record LogChannelOption(String name, boolean open, boolean fromLog) {

  /** Combines both lists, ignoring case and anything that isn't a channel, open ones first. */
  static List<LogChannelOption> merge(Collection<String> open, Collection<String> logged) {
    Map<String, LogChannelOption> byKey = new LinkedHashMap<>();
    open.forEach(name -> add(byKey, name, true, false));
    logged.forEach(name -> add(byKey, name, false, true));
    return byKey.values().stream()
        .sorted(
            Comparator.comparing(LogChannelOption::open)
                .reversed()
                .thenComparing(LogChannelOption::name, String.CASE_INSENSITIVE_ORDER))
        .toList();
  }

  private static void add(
      Map<String, LogChannelOption> byKey, String rawName, boolean open, boolean fromLog) {
    String name = Objects.toString(rawName, "").trim();
    if (!isChannelName(name)) return;
    byKey.merge(
        key(name),
        new LogChannelOption(name, open, fromLog),
        (a, b) -> new LogChannelOption(a.name(), a.open() || b.open(), a.fromLog() || b.fromLog()));
  }

  /** Returns the channels named in a filter such as "#a, #b". */
  static Set<String> parseList(String text) {
    Set<String> channels = new LinkedHashSet<>();
    for (String token : text.split("[,;\\s]+")) {
      if (isChannelName(token)) channels.add(token);
    }
    return channels;
  }

  static boolean isChannelName(String name) {
    return name.startsWith("#") || name.startsWith("&");
  }

  static String key(String name) {
    return name.trim().toLowerCase(Locale.ROOT);
  }

  String key() {
    return key(name);
  }

  /** Whether the name contains every word of the filter, ignoring case. */
  boolean matches(String filter) {
    String key = key();
    for (String word : filter.trim().toLowerCase(Locale.ROOT).split("\\s+")) {
      if (!key.contains(word)) return false;
    }
    return true;
  }
}

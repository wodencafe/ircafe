package cafe.woden.ircclient.logging.internal.history;

import cafe.woden.ircclient.logging.history.HistoryLine;
import cafe.woden.ircclient.logging.internal.LogLine;
import cafe.woden.ircclient.model.LogDirection;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Turns persisted log lines into the {@link HistoryLine}s handed to whoever renders history. */
final class HistoryLines {

  private HistoryLines() {}

  static List<HistoryLine> of(List<LogLine> lines) {
    if (lines == null || lines.isEmpty()) return List.of();
    List<HistoryLine> out = new ArrayList<>(lines.size());
    for (LogLine line : lines) {
      if (line != null) out.add(of(line));
    }
    return List.copyOf(out);
  }

  static HistoryLine of(LogLine line) {
    boolean outgoing = line.outgoingLocalEcho() || line.direction() == LogDirection.OUT;
    return new HistoryLine(
        line.kind(),
        line.fromNick(),
        line.text(),
        outgoing,
        line.tsEpochMs(),
        extractMessageId(line.metaJson()));
  }

  /** Pulls the {@code messageId} value out of a persisted line's meta JSON, or "" if absent. */
  static String extractMessageId(String metaJson) {
    String meta = Objects.toString(metaJson, "").trim();
    if (meta.isEmpty()) return "";
    String key = "\"messageId\"";
    int keyPos = meta.indexOf(key);
    if (keyPos < 0) return "";
    int colon = meta.indexOf(':', keyPos + key.length());
    if (colon < 0) return "";
    int firstQuote = meta.indexOf('"', colon + 1);
    if (firstQuote < 0) return "";

    StringBuilder out = new StringBuilder(32);
    boolean escaped = false;
    for (int i = firstQuote + 1; i < meta.length(); i++) {
      char c = meta.charAt(i);
      if (escaped) {
        out.append(c);
        escaped = false;
        continue;
      }
      if (c == '\\') {
        escaped = true;
        continue;
      }
      if (c == '"') {
        break;
      }
      out.append(c);
    }
    return out.toString().trim();
  }
}

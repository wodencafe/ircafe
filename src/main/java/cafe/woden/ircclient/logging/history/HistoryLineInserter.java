package cafe.woden.ircclient.logging.history;

import cafe.woden.ircclient.logging.LogLine;
import cafe.woden.ircclient.model.LogDirection;
import cafe.woden.ircclient.model.LogKind;
import cafe.woden.ircclient.model.TargetRef;
import java.util.Map;
import java.util.Objects;

/** Replays persisted log lines into a transcript at a chosen offset. */
final class HistoryLineInserter {

  private HistoryLineInserter() {}

  /**
   * Inserts one persisted line at {@code insertAt} and returns the offset just past it.
   *
   * <p>Callers decide which lines belong in a replay; nothing is filtered here.
   */
  static int insertAt(
      ChatHistoryTranscriptPort transcripts, TargetRef target, int insertAt, LogLine line) {
    if (line == null) return insertAt;
    if (target == null) return insertAt;

    boolean outgoing = line.outgoingLocalEcho() || line.direction() == LogDirection.OUT;
    LogKind kind = line.kind();
    if (kind == null) kind = LogKind.STATUS;
    String messageId = extractMessageId(line.metaJson());
    Map<String, String> ircv3Tags = Map.of();

    return switch (kind) {
      case CHAT ->
          transcripts.insertChatFromHistoryAt(
              target,
              insertAt,
              line.fromNick(),
              line.text(),
              outgoing,
              line.tsEpochMs(),
              messageId,
              ircv3Tags);
      case ACTION ->
          transcripts.insertActionFromHistoryAt(
              target,
              insertAt,
              line.fromNick(),
              line.text(),
              outgoing,
              line.tsEpochMs(),
              messageId,
              ircv3Tags);
      case NOTICE ->
          transcripts.insertNoticeFromHistoryAt(
              target,
              insertAt,
              line.fromNick(),
              line.text(),
              line.tsEpochMs(),
              messageId,
              ircv3Tags);
      case STATUS ->
          transcripts.insertStatusFromHistoryAt(
              target, insertAt, line.fromNick(), line.text(), line.tsEpochMs());
      case ERROR ->
          transcripts.insertErrorFromHistoryAt(
              target, insertAt, line.fromNick(), line.text(), line.tsEpochMs());
      case PRESENCE ->
          transcripts.insertPresenceFromHistoryAt(target, insertAt, line.text(), line.tsEpochMs());
      case SPOILER ->
          transcripts.insertSpoilerChatFromHistoryAt(
              target, insertAt, line.fromNick(), line.text(), line.tsEpochMs());
    };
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

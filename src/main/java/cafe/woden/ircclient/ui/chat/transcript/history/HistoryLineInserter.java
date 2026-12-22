package cafe.woden.ircclient.ui.chat.transcript.history;

import cafe.woden.ircclient.logging.history.ChatHistoryTranscriptPort;
import cafe.woden.ircclient.logging.history.HistoryLine;
import cafe.woden.ircclient.model.TargetRef;
import java.util.Map;

/** Replays history lines into a transcript at a chosen offset. */
final class HistoryLineInserter {

  private HistoryLineInserter() {}

  /** Inserts one line at {@code insertAt} and returns the offset just past it. */
  static int insertAt(
      ChatHistoryTranscriptPort transcripts, TargetRef target, int insertAt, HistoryLine line) {
    if (line == null) return insertAt;
    if (target == null) return insertAt;

    String messageId = line.messageId();
    Map<String, String> ircv3Tags = Map.of();

    return switch (line.kind()) {
      case CHAT ->
          transcripts.insertChatFromHistoryAt(
              target,
              insertAt,
              line.fromNick(),
              line.text(),
              line.outgoing(),
              line.tsEpochMs(),
              messageId,
              ircv3Tags);
      case ACTION ->
          transcripts.insertActionFromHistoryAt(
              target,
              insertAt,
              line.fromNick(),
              line.text(),
              line.outgoing(),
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
}

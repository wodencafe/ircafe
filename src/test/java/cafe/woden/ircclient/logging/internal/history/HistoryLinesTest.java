package cafe.woden.ircclient.logging.internal.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cafe.woden.ircclient.logging.history.HistoryLine;
import cafe.woden.ircclient.logging.internal.LogLine;
import cafe.woden.ircclient.model.LogDirection;
import cafe.woden.ircclient.model.LogKind;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class HistoryLinesTest {

  @Test
  void carriesWhatTheTranscriptNeedsAndTheMessageIdFromMetaJson() {
    HistoryLine line =
        HistoryLines.of(
            logLine(LogKind.NOTICE, LogDirection.IN, false, "{\"messageId\":\"abc123\"}"));

    assertEquals(new HistoryLine(LogKind.NOTICE, "alice", "hello", false, 1000L, "abc123"), line);
  }

  @Test
  void treatsLocalEchoAndOutboundDirectionAsOutgoing() {
    assertTrue(HistoryLines.of(logLine(LogKind.CHAT, LogDirection.OUT, false, null)).outgoing());
    assertTrue(HistoryLines.of(logLine(LogKind.CHAT, LogDirection.IN, true, null)).outgoing());
    assertFalse(HistoryLines.of(logLine(LogKind.CHAT, LogDirection.IN, false, null)).outgoing());
  }

  @Test
  void convertsAListInOrderAndSkipsMissingLines() {
    List<LogLine> lines = new ArrayList<>();
    lines.add(logLine(LogKind.CHAT, LogDirection.IN, false, "{\"messageId\":\"one\"}"));
    lines.add(null);
    lines.add(logLine(LogKind.CHAT, LogDirection.IN, false, "{\"messageId\":\"two\"}"));

    assertEquals(
        List.of("one", "two"),
        HistoryLines.of(lines).stream().map(HistoryLine::messageId).toList());
    assertTrue(HistoryLines.of((List<LogLine>) null).isEmpty());
  }

  @Test
  void extractsTheMessageIdFromMetaJson() {
    assertEquals("", HistoryLines.extractMessageId(null));
    assertEquals("", HistoryLines.extractMessageId("{\"source\":\"chathistory\"}"));
    assertEquals(
        "abc123", HistoryLines.extractMessageId("{\"source\":\"x\", \"messageId\" : \"abc123\"}"));
    assertEquals("a\"b", HistoryLines.extractMessageId("{\"messageId\":\"a\\\"b\",\"k\":1}"));
  }

  @Test
  void aHistoryLineWithoutKindOrMessageIdGetsSafeDefaults() {
    HistoryLine line = new HistoryLine(null, "alice", "hello", false, 1000L, null);

    assertEquals(LogKind.STATUS, line.kind());
    assertEquals("", line.messageId());
  }

  private static LogLine logLine(
      LogKind kind, LogDirection direction, boolean localEcho, String metaJson) {
    return new LogLine(
        "libera", "#ircafe", 1000L, direction, kind, "alice", "hello", localEcho, false, metaJson);
  }
}

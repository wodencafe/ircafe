package cafe.woden.ircclient.logging.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.logging.LogLine;
import cafe.woden.ircclient.model.LogDirection;
import cafe.woden.ircclient.model.LogKind;
import cafe.woden.ircclient.model.TargetRef;
import java.util.Map;
import org.junit.jupiter.api.Test;

class HistoryLineInserterTest {

  private static final TargetRef TARGET = new TargetRef("libera", "#ircafe");

  private final ChatHistoryTranscriptPort transcripts = mock(ChatHistoryTranscriptPort.class);

  @Test
  void insertsAChatLineWithItsMessageIdAndReturnsTheOffsetPastIt() {
    when(transcripts.insertChatFromHistoryAt(
            TARGET, 5, "alice", "hello", false, 1000L, "abc123", Map.of()))
        .thenReturn(17);
    LogLine line = line(LogKind.CHAT, LogDirection.IN, false, "{\"messageId\":\"abc123\"}");

    assertEquals(17, HistoryLineInserter.insertAt(transcripts, TARGET, 5, line));
  }

  @Test
  void treatsLocalEchoAndOutboundDirectionAsOutgoing() {
    HistoryLineInserter.insertAt(
        transcripts, TARGET, 0, line(LogKind.CHAT, LogDirection.OUT, false, null));
    HistoryLineInserter.insertAt(
        transcripts, TARGET, 1, line(LogKind.ACTION, LogDirection.IN, true, null));

    verify(transcripts)
        .insertChatFromHistoryAt(TARGET, 0, "alice", "hello", true, 1000L, "", Map.of());
    verify(transcripts)
        .insertActionFromHistoryAt(TARGET, 1, "alice", "hello", true, 1000L, "", Map.of());
  }

  @Test
  void routesEachRemainingKindToItsOwnTranscriptInsert() {
    HistoryLineInserter.insertAt(
        transcripts, TARGET, 0, line(LogKind.NOTICE, LogDirection.IN, false, null));
    HistoryLineInserter.insertAt(
        transcripts, TARGET, 0, line(LogKind.STATUS, LogDirection.IN, false, null));
    HistoryLineInserter.insertAt(
        transcripts, TARGET, 0, line(LogKind.ERROR, LogDirection.IN, false, null));
    HistoryLineInserter.insertAt(
        transcripts, TARGET, 0, line(LogKind.PRESENCE, LogDirection.IN, false, null));
    HistoryLineInserter.insertAt(
        transcripts, TARGET, 0, line(LogKind.SPOILER, LogDirection.IN, false, null));

    verify(transcripts).insertNoticeFromHistoryAt(TARGET, 0, "alice", "hello", 1000L, "", Map.of());
    verify(transcripts).insertStatusFromHistoryAt(TARGET, 0, "alice", "hello", 1000L);
    verify(transcripts).insertErrorFromHistoryAt(TARGET, 0, "alice", "hello", 1000L);
    verify(transcripts).insertPresenceFromHistoryAt(TARGET, 0, "hello", 1000L);
    verify(transcripts).insertSpoilerChatFromHistoryAt(TARGET, 0, "alice", "hello", 1000L);
  }

  @Test
  void aMissingLineOrTargetInsertsNothingAndKeepsTheOffset() {
    assertEquals(9, HistoryLineInserter.insertAt(transcripts, TARGET, 9, null));
    assertEquals(
        9,
        HistoryLineInserter.insertAt(
            transcripts, null, 9, line(LogKind.CHAT, LogDirection.IN, false, null)));

    verifyNoInteractions(transcripts);
  }

  @Test
  void extractsTheMessageIdFromMetaJson() {
    assertEquals("", HistoryLineInserter.extractMessageId(null));
    assertEquals("", HistoryLineInserter.extractMessageId("{\"source\":\"chathistory\"}"));
    assertEquals(
        "abc123",
        HistoryLineInserter.extractMessageId("{\"source\":\"x\", \"messageId\" : \"abc123\"}"));
    assertEquals(
        "a\"b", HistoryLineInserter.extractMessageId("{\"messageId\":\"a\\\"b\",\"k\":1}"));
  }

  private static LogLine line(
      LogKind kind, LogDirection direction, boolean localEcho, String metaJson) {
    return new LogLine(
        "libera", "#ircafe", 1000L, direction, kind, "alice", "hello", localEcho, false, metaJson);
  }
}

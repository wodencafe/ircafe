package cafe.woden.ircclient.ui.chat.transcript.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.logging.history.ChatHistoryTranscriptPort;
import cafe.woden.ircclient.logging.history.HistoryLine;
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

    assertEquals(
        17,
        HistoryLineInserter.insertAt(transcripts, TARGET, 5, line(LogKind.CHAT, false, "abc123")));
  }

  @Test
  void passesOutgoingThroughForChatAndActionLines() {
    HistoryLineInserter.insertAt(transcripts, TARGET, 0, line(LogKind.CHAT, true, ""));
    HistoryLineInserter.insertAt(transcripts, TARGET, 1, line(LogKind.ACTION, true, ""));

    verify(transcripts)
        .insertChatFromHistoryAt(TARGET, 0, "alice", "hello", true, 1000L, "", Map.of());
    verify(transcripts)
        .insertActionFromHistoryAt(TARGET, 1, "alice", "hello", true, 1000L, "", Map.of());
  }

  @Test
  void routesEachRemainingKindToItsOwnTranscriptInsert() {
    HistoryLineInserter.insertAt(transcripts, TARGET, 0, line(LogKind.NOTICE, false, ""));
    HistoryLineInserter.insertAt(transcripts, TARGET, 0, line(LogKind.STATUS, false, ""));
    HistoryLineInserter.insertAt(transcripts, TARGET, 0, line(LogKind.ERROR, false, ""));
    HistoryLineInserter.insertAt(transcripts, TARGET, 0, line(LogKind.PRESENCE, false, ""));
    HistoryLineInserter.insertAt(transcripts, TARGET, 0, line(LogKind.SPOILER, false, ""));

    verify(transcripts).insertNoticeFromHistoryAt(TARGET, 0, "alice", "hello", 1000L, "", Map.of());
    verify(transcripts).insertStatusFromHistoryAt(TARGET, 0, "alice", "hello", 1000L);
    verify(transcripts).insertErrorFromHistoryAt(TARGET, 0, "alice", "hello", 1000L);
    verify(transcripts).insertPresenceFromHistoryAt(TARGET, 0, "hello", 1000L);
    verify(transcripts).insertSpoilerChatFromHistoryAt(TARGET, 0, "alice", "hello", 1000L);
  }

  @Test
  void aLineWithoutAKindIsInsertedAsStatus() {
    HistoryLineInserter.insertAt(transcripts, TARGET, 3, line(null, false, null));

    verify(transcripts).insertStatusFromHistoryAt(TARGET, 3, "alice", "hello", 1000L);
  }

  @Test
  void aMissingLineOrTargetInsertsNothingAndKeepsTheOffset() {
    assertEquals(9, HistoryLineInserter.insertAt(transcripts, TARGET, 9, null));
    assertEquals(
        9, HistoryLineInserter.insertAt(transcripts, null, 9, line(LogKind.CHAT, false, "")));

    verifyNoInteractions(transcripts);
  }

  private static HistoryLine line(LogKind kind, boolean outgoing, String messageId) {
    return new HistoryLine(kind, "alice", "hello", outgoing, 1000L, messageId);
  }
}

package cafe.woden.ircclient.ui.chat.transcript.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.logging.history.ChatHistoryTranscriptPort;
import org.junit.jupiter.api.Test;

class HistoryReplaySettingsTest {

  private final ChatHistoryTranscriptPort transcripts = mock(ChatHistoryTranscriptPort.class);

  @Test
  void chunkSizeDefaultsWhenUnsetAndIsCapped() {
    assertEquals(20, HistoryReplaySettings.loadOlderChunkSize(transcripts));

    when(transcripts.chatHistoryLoadOlderChunkSize()).thenReturn(120);
    assertEquals(120, HistoryReplaySettings.loadOlderChunkSize(transcripts));

    when(transcripts.chatHistoryLoadOlderChunkSize()).thenReturn(9_000);
    assertEquals(500, HistoryReplaySettings.loadOlderChunkSize(transcripts));
  }

  @Test
  void chunkDelayAllowsZeroDefaultsWhenNegativeAndIsCapped() {
    assertEquals(0, HistoryReplaySettings.loadOlderChunkDelayMs(transcripts));

    when(transcripts.chatHistoryLoadOlderChunkDelayMs()).thenReturn(-1);
    assertEquals(10, HistoryReplaySettings.loadOlderChunkDelayMs(transcripts));

    when(transcripts.chatHistoryLoadOlderChunkDelayMs()).thenReturn(60_000);
    assertEquals(1_000, HistoryReplaySettings.loadOlderChunkDelayMs(transcripts));
  }

  @Test
  void edtBudgetDefaultsWhenUnsetAndNeverExceedsOneFrame() {
    assertEquals(6, HistoryReplaySettings.loadOlderChunkEdtBudgetMs(transcripts));

    when(transcripts.chatHistoryLoadOlderChunkEdtBudgetMs()).thenReturn(500);
    assertEquals(33, HistoryReplaySettings.loadOlderChunkEdtBudgetMs(transcripts));
  }

  @Test
  void unreadableSettingsFallBackInsteadOfFailingTheRender() {
    IllegalStateException unreadable = new IllegalStateException("settings unavailable");
    when(transcripts.chatHistoryLoadOlderChunkSize()).thenThrow(unreadable);
    when(transcripts.chatHistoryLockViewportDuringLoadOlder()).thenThrow(unreadable);
    when(transcripts.chatHistoryPageSize()).thenThrow(unreadable);

    assertEquals(20, HistoryReplaySettings.loadOlderChunkSize(transcripts));
    assertTrue(HistoryReplaySettings.lockViewportDuringLoadOlder(transcripts));
    assertEquals(75, HistoryReplaySettings.pageSize(transcripts, 75));
  }

  @Test
  void readableLockAndPageSizeSettingsAreUsedAsIs() {
    when(transcripts.chatHistoryPageSize()).thenReturn(40);

    assertFalse(HistoryReplaySettings.lockViewportDuringLoadOlder(transcripts));
    assertEquals(40, HistoryReplaySettings.pageSize(transcripts, 75));
  }
}

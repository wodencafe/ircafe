package cafe.woden.ircclient.logging.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class ChatHistorySettingsTest {

  private final ChatHistoryTranscriptPort transcripts = mock(ChatHistoryTranscriptPort.class);

  @Test
  void chunkSizeDefaultsWhenUnsetAndIsCapped() {
    assertEquals(20, ChatHistorySettings.loadOlderChunkSize(transcripts));

    when(transcripts.chatHistoryLoadOlderChunkSize()).thenReturn(120);
    assertEquals(120, ChatHistorySettings.loadOlderChunkSize(transcripts));

    when(transcripts.chatHistoryLoadOlderChunkSize()).thenReturn(9_000);
    assertEquals(500, ChatHistorySettings.loadOlderChunkSize(transcripts));
  }

  @Test
  void chunkDelayAllowsZeroDefaultsWhenNegativeAndIsCapped() {
    assertEquals(0, ChatHistorySettings.loadOlderChunkDelayMs(transcripts));

    when(transcripts.chatHistoryLoadOlderChunkDelayMs()).thenReturn(-1);
    assertEquals(10, ChatHistorySettings.loadOlderChunkDelayMs(transcripts));

    when(transcripts.chatHistoryLoadOlderChunkDelayMs()).thenReturn(60_000);
    assertEquals(1_000, ChatHistorySettings.loadOlderChunkDelayMs(transcripts));
  }

  @Test
  void edtBudgetDefaultsWhenUnsetAndNeverExceedsOneFrame() {
    assertEquals(6, ChatHistorySettings.loadOlderChunkEdtBudgetMs(transcripts));

    when(transcripts.chatHistoryLoadOlderChunkEdtBudgetMs()).thenReturn(500);
    assertEquals(33, ChatHistorySettings.loadOlderChunkEdtBudgetMs(transcripts));
  }

  @Test
  void remoteTimeoutsAndWindowDefaultWhenUnsetAndAreCapped() {
    assertEquals(Duration.ofSeconds(6), ChatHistorySettings.remoteRequestTimeout(transcripts));
    assertEquals(Duration.ofSeconds(18), ChatHistorySettings.remoteZncPlaybackTimeout(transcripts));
    assertEquals(Duration.ofMinutes(360), ChatHistorySettings.remoteZncPlaybackWindow(transcripts));

    when(transcripts.chatHistoryRemoteRequestTimeoutSeconds()).thenReturn(9_999);
    when(transcripts.chatHistoryRemoteZncPlaybackTimeoutSeconds()).thenReturn(9_999);
    when(transcripts.chatHistoryRemoteZncPlaybackWindowMinutes()).thenReturn(99_999);
    assertEquals(Duration.ofSeconds(120), ChatHistorySettings.remoteRequestTimeout(transcripts));
    assertEquals(
        Duration.ofSeconds(300), ChatHistorySettings.remoteZncPlaybackTimeout(transcripts));
    assertEquals(
        Duration.ofMinutes(1440), ChatHistorySettings.remoteZncPlaybackWindow(transcripts));
  }

  @Test
  void unreadableSettingsFallBackInsteadOfFailingTheLoad() {
    IllegalStateException unreadable = new IllegalStateException("settings unavailable");
    when(transcripts.chatHistoryLoadOlderChunkSize()).thenThrow(unreadable);
    when(transcripts.chatHistoryLockViewportDuringLoadOlder()).thenThrow(unreadable);
    when(transcripts.chatHistoryPageSize()).thenThrow(unreadable);
    when(transcripts.chatHistoryRemoteRequestTimeoutSeconds()).thenThrow(unreadable);

    assertEquals(20, ChatHistorySettings.loadOlderChunkSize(transcripts));
    assertTrue(ChatHistorySettings.lockViewportDuringLoadOlder(transcripts));
    assertEquals(75, ChatHistorySettings.pageSize(transcripts, 75));
    assertEquals(Duration.ofSeconds(6), ChatHistorySettings.remoteRequestTimeout(transcripts));
  }

  @Test
  void readableLockAndPageSizeSettingsAreUsedAsIs() {
    when(transcripts.chatHistoryPageSize()).thenReturn(40);

    assertFalse(ChatHistorySettings.lockViewportDuringLoadOlder(transcripts));
    assertEquals(40, ChatHistorySettings.pageSize(transcripts, 75));
  }
}

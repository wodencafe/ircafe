package cafe.woden.ircclient.logging.internal.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.logging.history.ChatHistoryTranscriptPort;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class ChatHistorySettingsTest {

  private final ChatHistoryTranscriptPort transcripts = mock(ChatHistoryTranscriptPort.class);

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
  void anUnreadableTimeoutFallsBackInsteadOfFailingTheLoad() {
    when(transcripts.chatHistoryRemoteRequestTimeoutSeconds())
        .thenThrow(new IllegalStateException("settings unavailable"));

    assertEquals(Duration.ofSeconds(6), ChatHistorySettings.remoteRequestTimeout(transcripts));
  }
}

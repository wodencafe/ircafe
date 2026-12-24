package cafe.woden.ircclient.logging.internal.history;

import cafe.woden.ircclient.logging.history.ChatHistoryTranscriptPort;
import java.time.Duration;

/**
 * Reads remote-history timing values through the transcript port, applying defaults and bounds so a
 * missing or out-of-range setting can never stall a history load.
 */
final class ChatHistorySettings {

  private static final int DEFAULT_REMOTE_REQUEST_TIMEOUT_SECONDS = 6;
  private static final int DEFAULT_REMOTE_ZNC_PLAYBACK_TIMEOUT_SECONDS = 18;
  private static final int DEFAULT_REMOTE_ZNC_PLAYBACK_WINDOW_MINUTES = 360;

  private ChatHistorySettings() {}

  static Duration remoteRequestTimeout(ChatHistoryTranscriptPort transcripts) {
    int seconds = 0;
    try {
      seconds = transcripts.chatHistoryRemoteRequestTimeoutSeconds();
    } catch (Exception ignored) {
      seconds = 0;
    }
    if (seconds <= 0) seconds = DEFAULT_REMOTE_REQUEST_TIMEOUT_SECONDS;
    if (seconds > 120) seconds = 120;
    return Duration.ofSeconds(seconds);
  }

  static Duration remoteZncPlaybackTimeout(ChatHistoryTranscriptPort transcripts) {
    int seconds = 0;
    try {
      seconds = transcripts.chatHistoryRemoteZncPlaybackTimeoutSeconds();
    } catch (Exception ignored) {
      seconds = 0;
    }
    if (seconds <= 0) seconds = DEFAULT_REMOTE_ZNC_PLAYBACK_TIMEOUT_SECONDS;
    if (seconds > 300) seconds = 300;
    return Duration.ofSeconds(seconds);
  }

  static Duration remoteZncPlaybackWindow(ChatHistoryTranscriptPort transcripts) {
    int minutes = 0;
    try {
      minutes = transcripts.chatHistoryRemoteZncPlaybackWindowMinutes();
    } catch (Exception ignored) {
      minutes = 0;
    }
    if (minutes <= 0) minutes = DEFAULT_REMOTE_ZNC_PLAYBACK_WINDOW_MINUTES;
    if (minutes > 1440) minutes = 1440;
    return Duration.ofMinutes(minutes);
  }
}

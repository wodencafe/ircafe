package cafe.woden.ircclient.logging.history;

import java.time.Duration;

/**
 * Reads chat-history tuning values through the transcript port, applying defaults and bounds so a
 * missing or out-of-range setting can never stall or flood a history load.
 */
final class ChatHistorySettings {

  private static final int DEFAULT_LOAD_OLDER_INSERT_CHUNK_SIZE = 20;
  private static final int DEFAULT_LOAD_OLDER_CHUNK_DELAY_MS = 10;
  private static final int DEFAULT_LOAD_OLDER_CHUNK_EDT_BUDGET_MS = 6;
  private static final int DEFAULT_REMOTE_REQUEST_TIMEOUT_SECONDS = 6;
  private static final int DEFAULT_REMOTE_ZNC_PLAYBACK_TIMEOUT_SECONDS = 18;
  private static final int DEFAULT_REMOTE_ZNC_PLAYBACK_WINDOW_MINUTES = 360;

  private ChatHistorySettings() {}

  static int loadOlderChunkSize(ChatHistoryTranscriptPort transcripts) {
    int v = 0;
    try {
      v = transcripts.chatHistoryLoadOlderChunkSize();
    } catch (Exception ignored) {
      v = 0;
    }
    if (v <= 0) v = DEFAULT_LOAD_OLDER_INSERT_CHUNK_SIZE;
    if (v > 500) v = 500;
    return v;
  }

  static int loadOlderChunkDelayMs(ChatHistoryTranscriptPort transcripts) {
    int v = 0;
    try {
      v = transcripts.chatHistoryLoadOlderChunkDelayMs();
    } catch (Exception ignored) {
      v = 0;
    }
    if (v < 0) v = DEFAULT_LOAD_OLDER_CHUNK_DELAY_MS;
    if (v > 1_000) v = 1_000;
    return v;
  }

  static int loadOlderChunkEdtBudgetMs(ChatHistoryTranscriptPort transcripts) {
    int v = 0;
    try {
      v = transcripts.chatHistoryLoadOlderChunkEdtBudgetMs();
    } catch (Exception ignored) {
      v = 0;
    }
    if (v <= 0) v = DEFAULT_LOAD_OLDER_CHUNK_EDT_BUDGET_MS;
    if (v < 1) v = 1;
    if (v > 33) v = 33;
    return v;
  }

  static boolean lockViewportDuringLoadOlder(ChatHistoryTranscriptPort transcripts) {
    try {
      return transcripts.chatHistoryLockViewportDuringLoadOlder();
    } catch (Exception ignored) {
      return true;
    }
  }

  /** The configured page size, or {@code fallback} when the setting cannot be read. */
  static int pageSize(ChatHistoryTranscriptPort transcripts, int fallback) {
    try {
      return transcripts.chatHistoryPageSize();
    } catch (Exception ignored) {
      return fallback;
    }
  }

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

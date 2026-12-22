package cafe.woden.ircclient.ui.chat.transcript.history;

import cafe.woden.ircclient.logging.history.ChatHistoryTranscriptPort;

/**
 * Reads history-rendering tuning values through the transcript port, applying defaults and bounds
 * so a missing or out-of-range setting can never stall or flood the EDT.
 */
final class HistoryReplaySettings {

  private static final int DEFAULT_LOAD_OLDER_INSERT_CHUNK_SIZE = 20;
  private static final int DEFAULT_LOAD_OLDER_CHUNK_DELAY_MS = 10;
  private static final int DEFAULT_LOAD_OLDER_CHUNK_EDT_BUDGET_MS = 6;

  private HistoryReplaySettings() {}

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
}

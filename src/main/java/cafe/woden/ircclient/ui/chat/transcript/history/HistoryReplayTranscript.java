package cafe.woden.ircclient.ui.chat.transcript.history;

import cafe.woden.ircclient.logging.history.ChatHistoryTranscriptPort;
import cafe.woden.ircclient.model.TargetRef;
import java.awt.Component;
import java.util.Map;
import java.util.function.BooleanSupplier;
import javax.swing.text.StyledDocument;

/**
 * The transcript as history replay sees it: everything the history services may ask of it, plus the
 * Swing-facing operations needed to put lines on screen.
 *
 * <p>Only the UI module uses this view. History services see {@link ChatHistoryTranscriptPort},
 * which carries no Swing types.
 */
public interface HistoryReplayTranscript extends ChatHistoryTranscriptPort {

  StyledDocument document(TargetRef ref);

  /** Puts the paging control in the transcript if it is not there yet, and returns it. */
  Component ensureLoadOlderMessagesControl(TargetRef ref);

  @Override
  default void showLoadOlderMessagesControl(TargetRef ref) {
    ensureLoadOlderMessagesControl(ref);
  }

  void setLoadOlderMessagesControlHandler(TargetRef ref, BooleanSupplier onLoad);

  void beginHistoryInsertBatch(TargetRef ref);

  /**
   * Optional batch hint for callers that want to force lightweight text insertion for the current
   * history batch (for example, during experimental smoothness modes).
   */
  default void beginHistoryInsertBatch(TargetRef ref, boolean forceDeferRichText) {
    beginHistoryInsertBatch(ref);
  }

  void endHistoryInsertBatch(TargetRef ref);

  int loadOlderInsertOffset(TargetRef ref);

  boolean hasContentAfterOffset(TargetRef ref, int offset);

  void ensureHistoryDivider(TargetRef ref, int insertAt, String labelText);

  void markHistoryDividerPending(TargetRef ref, String labelText);

  int insertChatFromHistoryAt(
      TargetRef ref,
      int insertAt,
      String from,
      String text,
      boolean outgoingLocalEcho,
      long tsEpochMs);

  default int insertChatFromHistoryAt(
      TargetRef ref,
      int insertAt,
      String from,
      String text,
      boolean outgoingLocalEcho,
      long tsEpochMs,
      String messageId,
      Map<String, String> ircv3Tags) {
    return insertChatFromHistoryAt(ref, insertAt, from, text, outgoingLocalEcho, tsEpochMs);
  }

  int insertActionFromHistoryAt(
      TargetRef ref,
      int insertAt,
      String from,
      String text,
      boolean outgoingLocalEcho,
      long tsEpochMs);

  default int insertActionFromHistoryAt(
      TargetRef ref,
      int insertAt,
      String from,
      String text,
      boolean outgoingLocalEcho,
      long tsEpochMs,
      String messageId,
      Map<String, String> ircv3Tags) {
    return insertActionFromHistoryAt(ref, insertAt, from, text, outgoingLocalEcho, tsEpochMs);
  }

  int insertNoticeFromHistoryAt(
      TargetRef ref, int insertAt, String from, String text, long tsEpochMs);

  default int insertNoticeFromHistoryAt(
      TargetRef ref,
      int insertAt,
      String from,
      String text,
      long tsEpochMs,
      String messageId,
      Map<String, String> ircv3Tags) {
    return insertNoticeFromHistoryAt(ref, insertAt, from, text, tsEpochMs);
  }

  int insertStatusFromHistoryAt(
      TargetRef ref, int insertAt, String from, String text, long tsEpochMs);

  int insertErrorFromHistoryAt(
      TargetRef ref, int insertAt, String from, String text, long tsEpochMs);

  int insertPresenceFromHistoryAt(TargetRef ref, int insertAt, String text, long tsEpochMs);

  int insertSpoilerChatFromHistoryAt(
      TargetRef ref, int insertAt, String from, String text, long tsEpochMs);

  int chatHistoryPageSize();

  int chatHistoryLoadOlderChunkSize();

  int chatHistoryLoadOlderChunkDelayMs();

  int chatHistoryLoadOlderChunkEdtBudgetMs();

  boolean chatHistoryLockViewportDuringLoadOlder();
}

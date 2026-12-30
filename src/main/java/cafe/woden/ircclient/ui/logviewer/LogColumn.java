package cafe.woden.ircclient.ui.logviewer;

import cafe.woden.ircclient.logging.viewer.ChatLogViewerRow;
import cafe.woden.ircclient.ui.localization.UiMessages;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Columns of the log viewer's results, in the order they are shown. */
enum LogColumn {
  TIME("logViewer.column.time", 165, false, row -> formatTime(row.tsEpochMs())),
  NICK("logViewer.column.nick", 120, false, ChatLogViewerRow::fromNick),
  MESSAGE("logViewer.column.message", 640, false, ChatLogViewerRow::text),
  CHANNEL("logViewer.column.channel", 160, false, ChatLogViewerRow::target),
  HOSTMASK("logViewer.column.hostmask", 250, true, ChatLogViewerRow::hostmask),
  KIND("logViewer.column.kind", 90, true, row -> row.kind().name()),
  DIRECTION("logViewer.column.direction", 95, true, row -> row.direction().name()),
  MESSAGE_ID("logViewer.column.messageId", 230, true, ChatLogViewerRow::messageId),
  TAGS("logViewer.column.messageTags", 320, true, row -> formatTags(row.ircv3Tags())),
  META("logViewer.column.meta", 420, true, ChatLogViewerRow::metaJson);

  private static final UiMessages MESSAGES = UiMessages.bundledDefaults();
  private static final DateTimeFormatter TIME_FORMAT =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

  private final String code;
  private final int preferredWidth;
  private final boolean optional;
  private final Function<ChatLogViewerRow, String> value;

  LogColumn(
      String code, int preferredWidth, boolean optional, Function<ChatLogViewerRow, String> value) {
    this.code = code;
    this.preferredWidth = preferredWidth;
    this.optional = optional;
    this.value = value;
  }

  String title() {
    return MESSAGES.text(code);
  }

  int preferredWidth() {
    return preferredWidth;
  }

  /** Returns whether the column starts hidden and can be shown by the user. */
  boolean optional() {
    return optional;
  }

  String valueOf(ChatLogViewerRow row) {
    return value.apply(row);
  }

  /** Returns the local date and time, or nothing when the time is unknown. */
  static String formatTime(long epochMs) {
    if (epochMs <= 0L) return "";
    try {
      return TIME_FORMAT.format(Instant.ofEpochMilli(epochMs));
    } catch (RuntimeException e) {
      return String.valueOf(epochMs);
    }
  }

  static String formatTags(Map<String, String> tags) {
    return tags.entrySet().stream()
        .map(tag -> formatTag(tag.getKey().trim(), tag.getValue().trim()))
        .collect(Collectors.joining("; "));
  }

  private static String formatTag(String key, String value) {
    return value.isEmpty() ? key : key + "=" + value;
  }
}

package cafe.woden.ircclient.ui.logviewer;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cafe.woden.ircclient.logging.viewer.ChatLogViewerRow;
import cafe.woden.ircclient.model.LogDirection;
import cafe.woden.ircclient.model.LogKind;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LogColumnTest {

  @Test
  void readsEveryColumnFromARow() {
    long at =
        LocalDateTime.of(2026, 2, 20, 12, 34, 5)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli();
    ChatLogViewerRow row =
        new ChatLogViewerRow(
            7,
            "libera",
            "#ircafe",
            at,
            LogDirection.OUT,
            LogKind.ACTION,
            "alice",
            "alice!u@h",
            "waves",
            "id-7",
            Map.of("account", "al"),
            "{}");

    assertEquals(
        List.of(
            "2026-02-20 12:34:05",
            "alice",
            "waves",
            "#ircafe",
            "alice!u@h",
            "ACTION",
            "OUT",
            "id-7",
            "account=al",
            "{}"),
        Arrays.stream(LogColumn.values()).map(column -> column.valueOf(row)).toList());
  }

  @Test
  void leavesOutUnknownTimesAndEmptyTagValues() {
    assertEquals("", LogColumn.formatTime(0));
    assertEquals("", LogColumn.formatTags(Map.of()));
    assertEquals("bot", LogColumn.formatTags(Map.of("bot", " ")));
    assertEquals(2, LogColumn.formatTags(Map.of("bot", "", "account", "al")).split("; ").length);
  }
}

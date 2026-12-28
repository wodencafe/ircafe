package cafe.woden.ircclient.notify.api.panel;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class NotificationPanelExportFilePlannerTest {

  @Test
  void buildsSanitizedDefaultFileNames() {
    String fileName =
        NotificationPanelExportFilePlanner.defaultFileName(
            true, " Libera/Test Server ", Instant.parse("2026-07-07T22:15:30Z"), ZoneId.of("UTC"));

    assertEquals("ircafe-notifications-selected-Libera_Test_Server-20260707-221530.csv", fileName);
  }

  @Test
  void defaultsBlankServerToServer() {
    String fileName =
        NotificationPanelExportFilePlanner.defaultFileName(
            false, " ", Instant.parse("2026-07-07T22:15:30Z"), ZoneId.of("UTC"));

    assertEquals("ircafe-notifications-server-20260707-221530.csv", fileName);
  }
}

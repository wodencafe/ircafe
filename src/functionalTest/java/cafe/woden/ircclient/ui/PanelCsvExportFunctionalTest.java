package cafe.woden.ircclient.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.diagnostics.api.RuntimeDiagnosticEvent;
import cafe.woden.ircclient.logging.viewer.ChatLogViewerResult;
import cafe.woden.ircclient.logging.viewer.ChatLogViewerRow;
import cafe.woden.ircclient.logging.viewer.ChatLogViewerService;
import cafe.woden.ircclient.model.LogDirection;
import cafe.woden.ircclient.model.LogKind;
import cafe.woden.ircclient.notifications.api.HighlightEvent;
import cafe.woden.ircclient.notifications.api.NotificationStorePort;
import cafe.woden.ircclient.notifications.api.RuleMatchEvent;
import cafe.woden.ircclient.ui.application.InboundDedupDiagnosticsPanel;
import cafe.woden.ircclient.ui.application.RuntimeEventsPanel;
import cafe.woden.ircclient.ui.logviewer.LogViewerPanel;
import cafe.woden.ircclient.ui.notifications.NotificationsPanel;
import io.reactivex.rxjava3.core.Flowable;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.Predicate;
import java.util.zip.ZipFile;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Checks the whole of each CSV file that panels save through their export controls. */
class PanelCsvExportFunctionalTest {

  private static final long TIMEOUT_MS = 15_000;
  private static final Instant AT = Instant.parse("2026-03-01T10:15:30.123Z");

  @TempDir Path folder;

  private JTable table;

  @BeforeEach
  void needsADisplay() {
    assumeFalse(GraphicsEnvironment.isHeadless());
  }

  @AfterEach
  void closeWindows() throws Exception {
    onEdt(
        () -> {
          MenuSelectionManager.defaultManager().clearSelectedPath();
          for (Window window : Window.getWindows()) window.dispose();
          return null;
        });
  }

  @Test
  void runtimeEventsSavesEveryEventWithItsDetails() throws Exception {
    List<RuntimeDiagnosticEvent> events =
        List.of(
            new RuntimeDiagnosticEvent(AT, "WARN", "Refresh", "slow, again", "a \"b\"\nc"),
            new RuntimeDiagnosticEvent(AT, "INFO", "Start", "", ""));
    RuntimeEventsPanel panel =
        onEdt(() -> new RuntimeEventsPanel("Events", "", () -> events, null, "events"));
    show(panel);

    SwingUtilities.invokeLater(onEdt(() -> byTooltip(panel, "Export rows as CSV"))::doClick);
    save("Export Runtime Events", folder.resolve("events"));
    press(awaitDialog("Export Complete"), "OK");

    String time = time("HH:mm:ss");
    assertFile(
        "events.csv",
        "time,level,event,summary,details",
        time + ",WARN,Refresh,\"slow, again\",\"a \"\"b\"\"\nc\"",
        time + ",INFO,Start,,");
  }

  @Test
  void dedupBundleHoldsTheEventsWithUnixLineEndings() throws Exception {
    String record =
        "InboundMessageDedupDiagnostics[serverId=libera, target=#java, eventType=Message,"
            + " suppressedCount=2, suppressedTotal=5, messageIdSample=a,\"b\"]";
    List<RuntimeDiagnosticEvent> events =
        List.of(
            new RuntimeDiagnosticEvent(
                AT,
                "WARN",
                "Spring",
                record,
                "payloadType=cafe.woden.ircclient.app.core.IrcMediator$InboundMessageDedupDiagnostics"
                    + "\npayload="
                    + record),
            new RuntimeDiagnosticEvent(AT, "INFO", "Spring", "unrelated", ""));
    InboundDedupDiagnosticsPanel panel =
        onEdt(() -> new InboundDedupDiagnosticsPanel(() -> events, Flowable.never()));
    show(panel);

    String home = System.getProperty("user.home");
    System.setProperty("user.home", folder.toString());
    try {
      SwingUtilities.invokeLater(
          onEdt(() -> byTooltip(panel, "Export inbound dedup support bundle"))::doClick);
      press(awaitDialog("Export Complete"), "OK");
    } finally {
      System.setProperty("user.home", home);
    }

    Path bundles = folder.resolve(".config/ircafe/diagnostics/support");
    Path bundle;
    try (var files = Files.list(bundles)) {
      bundle = files.toList().getFirst();
    }
    try (ZipFile zip = new ZipFile(bundle.toFile())) {
      var entry =
          zip.stream()
              .filter(e -> e.getName().endsWith("inbound-dedup-events.csv"))
              .findFirst()
              .orElseThrow();
      assertEquals(
          "time,level,serverId,target,eventType,suppressedCount,suppressedTotal,"
              + "messageIdSample,summary\n"
              + time("yyyy-MM-dd HH:mm:ss.SSS")
              + ",WARN,libera,#java,Message,2,5,\"a,\"\"b\"\"\","
              + "\"libera #java Message suppressed=2 (total=5) msgid=a,\"\"b\"\"\"\n",
          new String(zip.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8));
    }
  }

  @Test
  void logViewerSavesTheVisibleColumnsInTheOrderShown() throws Exception {
    ChatLogViewerService service = mock(ChatLogViewerService.class);
    when(service.enabled()).thenReturn(true);
    when(service.listUniqueChannels(anyString(), anyInt())).thenReturn(List.of("#ircafe"));
    when(service.search(any()))
        .thenReturn(
            new ChatLogViewerResult(
                List.of(logRow(1, "bob", "one, \"two\"\nthree"), logRow(2, "alice", "café")),
                2,
                false,
                false));
    LogViewerPanel panel = onEdt(() -> new LogViewerPanel(service, server -> List.of()));
    try {
      show(panel);
      onEdt(
          () -> {
            panel.setServerId("libera");
            return null;
          });
      await(() -> table.getRowCount() == 2);
      AbstractButton export = onEdt(() -> byTooltip(panel, "Export visible rows to CSV"));
      await(export::isEnabled);
      onEdt(
          () -> {
            table.moveColumn(2, 0);
            while (table.getColumnCount() > 3) {
              table.removeColumn(table.getColumnModel().getColumn(3));
            }
            table.getRowSorter().toggleSortOrder(1);
            return null;
          });

      SwingUtilities.invokeLater(export::doClick);
      save("Export Logs", folder.resolve("logs"));
      await(() -> Files.exists(folder.resolve("logs.csv")) && export.isEnabled());
    } finally {
      onEdt(
          () -> {
            panel.close();
            return null;
          });
    }

    String time = time("yyyy-MM-dd HH:mm:ss");
    assertFile(
        "logs.csv",
        "Message,Time,Nick",
        "café," + time + ",alice",
        "\"one, \"\"two\"\"\nthree\"," + time + ",bob");
  }

  @Test
  void notificationsSavesAllOrOnlyTheSelectedRows() throws Exception {
    NotificationStorePort store = mock(NotificationStorePort.class);
    when(store.changes()).thenReturn(Flowable.never());
    when(store.listAll("libera"))
        .thenReturn(List.of(new HighlightEvent("libera", "#a", "bob", "hi, \"you\"", AT, "m1")));
    when(store.listAllRuleMatches("libera"))
        .thenReturn(
            List.of(new RuleMatchEvent("libera", "#b", "alice", "Rule", "deploy", AT, "m2")));
    when(store.listAllIrcEventRules("libera")).thenReturn(List.of());
    NotificationsPanel panel = onEdt(() -> new NotificationsPanel(store, "libera", null));
    try {
      show(panel);
      await(() -> table.getRowCount() == 2);
      onEdt(
          () -> {
            table.getRowSorter().toggleSortOrder(2);
            table.moveColumn(4, 0);
            table.setRowSelectionInterval(1, 1);
            return null;
          });

      chooseFromMenu("Export all to CSV");
      save("Export Notifications", folder.resolve("all"));
      chooseFromMenu("Export selected to CSV");
      save("Export Selected Notifications", folder.resolve("one.CSV"));
    } finally {
      onEdt(
          () -> {
            panel.close();
            return null;
          });
    }

    String time = time("yyyy-MM-dd HH:mm:ss");
    String header = "Snippet,Time,Channel,From,Match";
    String bob = "\"hi, \"\"you\"\"\"," + time + ",#a,bob,(mention)";
    assertFile("all.csv", header, "deploy," + time + ",#b,alice,Rule", bob);
    assertFile("one.CSV", header, bob);
  }

  private static ChatLogViewerRow logRow(long id, String nick, String message) {
    return new ChatLogViewerRow(
        id,
        "libera",
        "#ircafe",
        AT.toEpochMilli(),
        LogDirection.IN,
        LogKind.CHAT,
        nick,
        nick + "!u@h",
        message,
        "msg-" + id,
        Map.of(),
        "{}");
  }

  private static String time(String pattern) {
    return DateTimeFormatter.ofPattern(pattern).withZone(ZoneId.systemDefault()).format(AT);
  }

  private void assertFile(String name, String... rows) throws Exception {
    String end = System.lineSeparator();
    assertEquals(String.join(end, rows) + end, Files.readString(folder.resolve(name)));
  }

  private void show(JComponent panel) throws Exception {
    onEdt(
        () -> {
          table = find(panel, JTable.class, t -> true);
          JFrame frame = new JFrame("CSV export test");
          frame.add(panel);
          frame.setSize(1000, 700);
          frame.setVisible(true);
          return null;
        });
  }

  private void chooseFromMenu(String text) throws Exception {
    AbstractButton item =
        onEdt(
            () -> {
              Rectangle cell = table.getCellRect(1, 0, true);
              for (int id : new int[] {MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED}) {
                table.dispatchEvent(
                    new MouseEvent(
                        table, id, 0L, 0, cell.x + 5, cell.y + 5, 1, true, MouseEvent.BUTTON3));
              }
              JPopupMenu menu =
                  (JPopupMenu) MenuSelectionManager.defaultManager().getSelectedPath()[0];
              return find(menu, AbstractButton.class, b -> text.equals(b.getText()));
            });
    SwingUtilities.invokeLater(item::doClick);
  }

  private static void save(String title, Path path) throws Exception {
    JDialog dialog = awaitDialog(title);
    SwingUtilities.invokeLater(
        () -> {
          JFileChooser chooser = find(dialog, JFileChooser.class, c -> true);
          chooser.setSelectedFile(path.toFile());
          chooser.approveSelection();
        });
    awaitClosed(dialog);
  }

  private static void press(JDialog dialog, String text) throws Exception {
    onEdt(
        () -> {
          find(dialog, AbstractButton.class, b -> text.equals(b.getText())).doClick();
          return null;
        });
    awaitClosed(dialog);
  }

  private static void awaitClosed(JDialog dialog) throws Exception {
    await(() -> !dialog.isShowing());
    // Whatever opened the window carries on in its own event, which ends before this one runs.
    onEdt(() -> null);
  }

  private static JDialog awaitDialog(String title) throws Exception {
    JDialog[] found = new JDialog[1];
    await(
        () -> {
          for (Window window : Window.getWindows()) {
            if (window instanceof JDialog dialog
                && dialog.isShowing()
                && title.equals(dialog.getTitle())) {
              found[0] = dialog;
              return true;
            }
          }
          return false;
        });
    return found[0];
  }

  private static AbstractButton byTooltip(Container panel, String start) {
    return find(
        panel,
        AbstractButton.class,
        b -> b.getToolTipText() != null && b.getToolTipText().startsWith(start));
  }

  private static <T extends Component> T find(
      Container parent, Class<T> type, Predicate<T> matches) {
    T found = search(parent, type, matches);
    if (found == null) throw new AssertionError("No matching " + type.getSimpleName());
    return found;
  }

  private static <T extends Component> T search(
      Container parent, Class<T> type, Predicate<T> matches) {
    for (Component child : parent.getComponents()) {
      if (type.isInstance(child) && matches.test(type.cast(child))) return type.cast(child);
      if (child instanceof Container container) {
        T found = search(container, type, matches);
        if (found != null) return found;
      }
    }
    return null;
  }

  private static void await(Callable<Boolean> condition) throws Exception {
    long deadline = System.nanoTime() + TIMEOUT_MS * 1_000_000;
    while (!onEdt(condition)) {
      assertTrue(System.nanoTime() < deadline, "Timed out waiting for the window");
      Thread.sleep(20);
    }
  }

  private static <T> T onEdt(Callable<T> action) throws Exception {
    if (SwingUtilities.isEventDispatchThread()) return action.call();
    FutureTask<T> task = new FutureTask<>(action);
    SwingUtilities.invokeLater(task);
    return task.get();
  }
}

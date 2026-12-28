package cafe.woden.ircclient.ui.logviewer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.logging.viewer.ChatLogViewerResult;
import cafe.woden.ircclient.logging.viewer.ChatLogViewerRow;
import cafe.woden.ircclient.logging.viewer.ChatLogViewerService;
import cafe.woden.ircclient.model.LogDirection;
import cafe.woden.ircclient.model.LogKind;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import javax.swing.AbstractButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Reads search results in the log viewer: order, columns and the details of one line. */
class LogTableFunctionalTest {

  private static final long TIMEOUT_MS = 15_000;

  private final ChatLogViewerService service = mock(ChatLogViewerService.class);
  private LogViewerPanel panel;
  private JTable table;

  @BeforeEach
  void setUp() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless());
    when(service.enabled()).thenReturn(true);
    when(service.search(any()))
        .thenReturn(
            new ChatLogViewerResult(
                List.of(row(1, 10, "older"), row(2, 30, "newest"), row(3, 20, "newer")),
                3,
                false,
                false));
    onEdt(
        () -> {
          panel = new LogViewerPanel(service, server -> List.of());
          table = find(panel, JTable.class, t -> true);
          JFrame frame = new JFrame("Log table test");
          frame.add(panel);
          frame.setSize(1100, 800);
          frame.setVisible(true);
          panel.setServerId("libera");
          return null;
        });
    await(() -> table.getRowCount() == 3 && byTooltip(panel, "Choose visible columns").isEnabled());
  }

  @AfterEach
  void tearDown() throws Exception {
    onEdt(
        () -> {
          MenuSelectionManager.defaultManager().clearSelectedPath();
          if (panel != null) panel.close();
          for (Window window : Window.getWindows()) window.dispose();
          return null;
        });
  }

  @Test
  void listsTheNewestLineFirstWithTheMainColumns() throws Exception {
    assertEquals(List.of("Time", "Nick", "Message", "Channel"), onEdt(this::columns));
    assertEquals(
        List.of("newest", "newer", "older"),
        onEdt(() -> IntStream.range(0, 3).mapToObj(row -> table.getValueAt(row, 2)).toList()));
    assertEquals("2026-02-20 12:34:30", onEdt(() -> table.getValueAt(0, 0)));
  }

  @Test
  void showsAndHidesColumnsInTheirUsualPlaces() throws Exception {
    toggle("Meta");
    toggle("Kind");
    toggle("Hostmask");
    assertEquals(
        List.of("Time", "Nick", "Message", "Channel", "Hostmask", "Kind", "Meta"),
        onEdt(this::columns));
    assertEquals("alice!u@h", onEdt(() -> table.getValueAt(0, 4)));
    assertEquals(250, onEdt(() -> table.getColumnModel().getColumn(4).getPreferredWidth()));

    JPopupMenu menu = openColumns();
    assertEquals(
        List.of(
            "[x] Hostmask",
            "[x] Kind",
            "[ ] Direction",
            "[ ] Message ID",
            "[ ] Message Tags",
            "[x] Meta"),
        onEdt(() -> items(menu)));

    toggle("Kind");
    assertEquals(
        List.of("Time", "Nick", "Message", "Channel", "Hostmask", "Meta"), onEdt(this::columns));
  }

  @Test
  void doubleClickShowsEverythingLoggedForALine() throws Exception {
    onEdt(() -> click(1, 1, MouseEvent.BUTTON1));
    onEdt(() -> click(1, 2, MouseEvent.BUTTON3));
    assertFalse(onEdt(() -> details() != null));

    SwingUtilities.invokeLater(() -> click(1, 2, MouseEvent.BUTTON1));
    await(() -> details() != null);
    JDialog dialog = onEdt(LogTableFunctionalTest::details);
    assertEquals("Log Row Details - libera", dialog.getTitle());
    assertEquals(
        List.of(
            "3",
            "2026-02-20 12:34:20",
            "libera",
            "#ircafe",
            "alice",
            "alice!u@h",
            "IN",
            "CHAT",
            "id-3",
            "account=al",
            "{}"),
        onEdt(() -> texts(dialog, new ArrayList<>())));
    assertEquals("newer", onEdt(() -> find(dialog, JTextArea.class, a -> true).getText()));
    assertEquals(1, onEdt(table::getSelectedRow));

    onEdt(
        () -> {
          dialog.getRootPane().getDefaultButton().doClick();
          return null;
        });
    assertFalse(onEdt(dialog::isShowing));
  }

  private static ChatLogViewerRow row(long id, int second, String text) {
    long at =
        LocalDateTime.of(2026, 2, 20, 12, 34, second)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli();
    return new ChatLogViewerRow(
        id,
        "libera",
        "#ircafe",
        at,
        LogDirection.IN,
        LogKind.CHAT,
        "alice",
        "alice!u@h",
        text,
        "id-" + id,
        Map.of("account", "al"),
        "{}");
  }

  private List<String> columns() {
    return IntStream.range(0, table.getColumnCount()).mapToObj(table::getColumnName).toList();
  }

  private JPopupMenu openColumns() throws Exception {
    onEdt(
        () -> {
          MenuSelectionManager.defaultManager().clearSelectedPath();
          byTooltip(panel, "Choose visible columns").doClick();
          return null;
        });
    await(() -> MenuSelectionManager.defaultManager().getSelectedPath().length > 0);
    return onEdt(() -> (JPopupMenu) MenuSelectionManager.defaultManager().getSelectedPath()[0]);
  }

  private void toggle(String column) throws Exception {
    JPopupMenu menu = openColumns();
    onEdt(
        () -> {
          find(menu, JCheckBoxMenuItem.class, item -> column.equals(item.getText())).doClick();
          return null;
        });
  }

  private static List<String> items(JPopupMenu menu) {
    List<String> items = new ArrayList<>();
    for (Component child : menu.getComponents()) {
      JCheckBoxMenuItem item = (JCheckBoxMenuItem) child;
      items.add((item.isSelected() ? "[x] " : "[ ] ") + item.getText());
    }
    return items;
  }

  private Object click(int row, int count, int button) {
    Rectangle cell = table.getCellRect(row, 1, true);
    table.dispatchEvent(
        new MouseEvent(
            table, MouseEvent.MOUSE_CLICKED, 0L, 0, cell.x + 5, cell.y + 5, count, false, button));
    return null;
  }

  private static JDialog details() {
    for (Window window : Window.getWindows()) {
      if (window instanceof JDialog dialog
          && dialog.isShowing()
          && dialog.getTitle().startsWith("Log Row Details")) return dialog;
    }
    return null;
  }

  private static List<String> texts(Container parent, List<String> found) {
    for (Component child : parent.getComponents()) {
      if (child instanceof JTextField field) found.add(field.getText());
      else if (child instanceof Container container) texts(container, found);
    }
    return found;
  }

  private static AbstractButton byTooltip(Container parent, String start) {
    return find(
        parent,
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

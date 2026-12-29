package cafe.woden.ircclient.ui.interceptors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.interceptors.api.InterceptorHit;
import cafe.woden.ircclient.interceptors.api.InterceptorStorePort;
import cafe.woden.ircclient.model.InterceptorDefinition;
import cafe.woden.ircclient.model.InterceptorRule;
import cafe.woden.ircclient.model.InterceptorRuleMode;
import io.reactivex.rxjava3.processors.PublishProcessor;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.Predicate;
import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPopupMenu;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Exports hits through the interceptor panel's file dialog. */
class InterceptorHitsExportFunctionalTest {

  private static final long TIMEOUT_MS = 15_000;

  @TempDir Path folder;

  private final InterceptorStorePort store = mock(InterceptorStorePort.class);
  private final PublishProcessor<InterceptorStorePort.Change> changes = PublishProcessor.create();
  private InterceptorPanel panel;
  private JTable hits;

  @BeforeEach
  void setUp() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless());
    when(store.changes()).thenReturn(changes);
    when(store.interceptor("libera", "int-1")).thenReturn(definition());
    when(store.listHits(anyString(), anyString(), anyInt()))
        .thenReturn(List.of(hit(1, "bob", "first, with \"quotes\""), hit(2, "alice", "second")));
    onEdt(
        () -> {
          panel = new InterceptorPanel(store);
          hits = find(panel, JTable.class, t -> "Time".equals(t.getColumnName(0)));
          JFrame frame = new JFrame("Interceptor export test");
          frame.add(panel);
          frame.setSize(1000, 700);
          frame.setVisible(true);
          panel.setInterceptorTarget("libera", "int-1");
          return null;
        });
    await(() -> hits.getRowCount() == 2 && hits.isEnabled());
    onEdt(
        () -> {
          JTabbedPane tabs = find(panel, JTabbedPane.class, t -> true);
          for (int i = 0; i < tabs.getTabCount() && !hits.isShowing(); i++) {
            tabs.setSelectedIndex(i);
          }
          hits.getRowSorter().toggleSortOrder(2);
          return null;
        });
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
  void exportsEveryHitInTheOrderShown() throws Exception {
    onEdt(
        () -> {
          hits.moveColumn(7, 0);
          return null;
        });
    AbstractButton export = onEdt(() -> byTooltip(panel, "Export all interceptor hits"));

    save(export, "Export Interceptor Hits", folder.resolve("hits"));

    List<String> lines = Files.readAllLines(folder.resolve("hits.csv"));
    assertEquals("Message,Time,Server,From,Hostmask,Channel,Why,Event", lines.getFirst());
    assertTrue(lines.get(1).startsWith("second,"), lines.get(1));
    assertTrue(lines.get(1).endsWith(",libera,alice,alice!u@h,#ircafe,Rule 1,message"));
    assertTrue(lines.get(2).startsWith("\"first, with \"\"quotes\"\"\","), lines.get(2));
    assertEquals(3, lines.size());
    assertTrue(onEdt(() -> hasLabel("hits.csv")));
  }

  @Test
  void exportsOnlyTheSelectedHits() throws Exception {
    AbstractButton export =
        onEdt(
            () -> {
              hits.setRowSelectionInterval(1, 1);
              Rectangle cell = hits.getCellRect(1, 0, true);
              hits.dispatchEvent(
                  new MouseEvent(
                      hits,
                      MouseEvent.MOUSE_PRESSED,
                      0L,
                      0,
                      cell.x + 5,
                      cell.y + 5,
                      1,
                      true,
                      MouseEvent.BUTTON3));
              JPopupMenu menu =
                  (JPopupMenu) MenuSelectionManager.defaultManager().getSelectedPath()[0];
              return find(
                  menu, AbstractButton.class, b -> "Export selected to CSV".equals(b.getText()));
            });

    save(export, "Export Selected Interceptor Hits", folder.resolve("one.csv"));

    List<String> lines = Files.readAllLines(folder.resolve("one.csv"));
    assertEquals(2, lines.size());
    assertTrue(lines.getLast().contains(",bob,"), lines.getLast());
  }

  @Test
  void leavesOutHitsRemovedWhileChoosingTheFile() throws Exception {
    AbstractButton export = onEdt(() -> byTooltip(panel, "Export all interceptor hits"));
    SwingUtilities.invokeLater(export::doClick);
    JDialog dialog = awaitDialog(d -> "Export Interceptor Hits".equals(d.getTitle()));

    when(store.listHits(anyString(), anyString(), anyInt()))
        .thenReturn(List.of(hit(2, "alice", "second")));
    changes.onNext(new InterceptorStorePort.Change("libera", "int-1"));
    await(() -> hits.getRowCount() == 1);
    choose(dialog, folder.resolve("hits.csv"));

    List<String> lines = Files.readAllLines(folder.resolve("hits.csv"));
    assertEquals(2, lines.size());
    assertTrue(lines.getLast().contains(",alice,"), lines.getLast());
  }

  @Test
  void saysWhyAnExportFailed() throws Exception {
    Path file = Files.createFile(folder.resolve("not-a-folder"));
    AbstractButton export = onEdt(() -> byTooltip(panel, "Export all interceptor hits"));

    save(export, "Export Interceptor Hits", file.resolve("hits.csv"));

    press(awaitDialog(d -> "CSV Export Error".equals(d.getTitle())), "OK");
    assertTrue(onEdt(() -> hasLabel("not-a-folder")));
  }

  private boolean hasLabel(String text) {
    return search(panel, JLabel.class, l -> l.getText() != null && l.getText().contains(text))
        != null;
  }

  private static void save(AbstractButton opener, String title, Path path) throws Exception {
    SwingUtilities.invokeLater(opener::doClick);
    choose(awaitDialog(d -> title.equals(d.getTitle())), path);
  }

  private static void choose(JDialog dialog, Path path) throws Exception {
    onEdt(
        () -> {
          JFileChooser chooser = find(dialog, JFileChooser.class, c -> true);
          chooser.setSelectedFile(path.toFile());
          chooser.approveSelection();
          return null;
        });
    await(() -> !dialog.isDisplayable());
    // Whatever opened the window carries on in its own event, which ends before this one runs.
    onEdt(() -> null);
  }

  private static InterceptorHit hit(int second, String nick, String message) {
    return new InterceptorHit(
        "libera",
        "int-1",
        "Watcher",
        Instant.parse("2026-02-01T10:15:00Z").plusSeconds(second),
        "#ircafe",
        nick,
        nick + "!u@h",
        "message",
        "Rule 1",
        message,
        "msg-" + second);
  }

  private static InterceptorDefinition definition() {
    return new InterceptorDefinition(
        "int-1",
        "Watcher",
        true,
        "libera",
        InterceptorRuleMode.ALL,
        "",
        InterceptorRuleMode.NONE,
        "",
        false,
        true,
        false,
        "NOTIF_1",
        false,
        "",
        false,
        "",
        "",
        "",
        List.<InterceptorRule>of());
  }

  private static void press(JDialog dialog, String text) throws Exception {
    onEdt(() -> click(find(dialog, AbstractButton.class, b -> text.equals(b.getText()))));
    await(() -> !dialog.isDisplayable());
    // Whatever opened the window carries on in its own event, which ends before this one runs.
    onEdt(() -> null);
  }

  private static AbstractButton byTooltip(Container window, String start) {
    return find(
        window,
        AbstractButton.class,
        b -> b.getToolTipText() != null && b.getToolTipText().startsWith(start));
  }

  private static JDialog awaitDialog(Predicate<JDialog> matches) throws Exception {
    JDialog[] found = new JDialog[1];
    await(
        () -> {
          for (Window window : Window.getWindows()) {
            if (window instanceof JDialog dialog && dialog.isShowing() && matches.test(dialog)) {
              found[0] = dialog;
              return true;
            }
          }
          return false;
        });
    return found[0];
  }

  private static Object click(AbstractButton button) {
    button.doClick();
    return null;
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

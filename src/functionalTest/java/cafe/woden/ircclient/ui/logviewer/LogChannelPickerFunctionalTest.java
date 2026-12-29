package cafe.woden.ircclient.ui.logviewer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.logging.viewer.ChatLogViewerMatchMode;
import cafe.woden.ircclient.logging.viewer.ChatLogViewerResult;
import cafe.woden.ircclient.logging.viewer.ChatLogViewerService;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import javax.swing.AbstractButton;
import javax.swing.Action;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPopupMenu;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Picks channels to search in the log viewer, by mouse and keyboard. */
class LogChannelPickerFunctionalTest {

  private static final long TIMEOUT_MS = 15_000;

  private final ChatLogViewerService service = mock(ChatLogViewerService.class);
  private volatile List<String> open = List.of("#zed", "#Java");
  private volatile boolean logReadable = true;
  private LogViewerPanel panel;
  private JComboBox<?> mode;

  @BeforeEach
  void setUp() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless());
    when(service.enabled()).thenReturn(true);
    when(service.search(any())).thenReturn(new ChatLogViewerResult(List.of(), 0, false, false));
    when(service.listUniqueChannels(anyString(), anyInt()))
        .thenAnswer(
            call -> {
              if (!logReadable) throw new IllegalStateException("database closed");
              return List.of("#java", "#java-help", "alice");
            });
    onEdt(
        () -> {
          panel = new LogViewerPanel(service, server -> open);
          mode = find(panel, JComboBox.class, c -> has(c, ChatLogViewerMatchMode.LIST));
          JFrame frame = new JFrame("Channel picker test");
          frame.add(panel);
          frame.setSize(1100, 800);
          frame.setVisible(true);
          panel.setServerId("libera");
          mode.setSelectedItem(ChatLogViewerMatchMode.LIST);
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
  void ticksOpenAndFilteredChannelsAndAppliesEachChange() throws Exception {
    onEdt(() -> setText(channelField(), "#java-help"));
    JPopupMenu picker = openPicker();
    JList<?> list = onEdt(() -> find(picker, JList.class, l -> true));

    assertEquals(
        List.of("[x] #Java  (open, log)", "[x] #zed  (open)", "[x] #java-help  (log)"),
        onEdt(() -> rows(list)));
    assertTrue(onEdt(() -> hasLabel(picker, "Showing 3 of 3 channel(s). Selected: 3.")));
    assertTrue(onEdt(() -> hasLabel(panel, "Loaded 3 channel option(s).")));

    onEdt(() -> click(list, 1));
    assertEquals("#Java, #java-help", onEdt(() -> channelField().getText()));

    onEdt(() -> setText(find(picker, JTextField.class, f -> true), "HELP java"));
    assertEquals(List.of("[x] #java-help  (log)"), onEdt(() -> rows(list)));
    assertTrue(onEdt(() -> hasLabel(picker, "Showing 1 of 3 channel(s). Selected: 2.")));

    onEdt(() -> press(list, JComponent.WHEN_FOCUSED, "SPACE"));
    assertEquals("#Java", onEdt(() -> channelField().getText()));
    assertEquals(ChatLogViewerMatchMode.LIST, onEdt(mode::getSelectedItem));

    onEdt(() -> click(byTooltip(picker, "Clear channel search filter")));
    assertEquals(3, onEdt(() -> list.getModel().getSize()));
  }

  @Test
  void clearingEveryTickSearchesAnyChannel() throws Exception {
    JPopupMenu picker = openPicker();
    JList<?> list = onEdt(() -> find(picker, JList.class, l -> true));

    onEdt(() -> click(byTooltip(picker, "Clear selected channels")));
    assertEquals("", onEdt(() -> channelField().getText()));
    assertEquals(ChatLogViewerMatchMode.ANY, onEdt(mode::getSelectedItem));
    assertTrue(onEdt(() -> hasLabel(panel, "Channel filter set to Any.")));
    assertTrue(onEdt(() -> hasLabel(picker, "Showing 3 of 3 channel(s). Selected: 0.")));

    onEdt(() -> click(list, 2));
    assertEquals("#java-help", onEdt(() -> channelField().getText()));
    assertEquals(ChatLogViewerMatchMode.LIST, onEdt(mode::getSelectedItem));

    onEdt(() -> click(list, 2));
    assertEquals(ChatLogViewerMatchMode.ANY, onEdt(mode::getSelectedItem));
  }

  @Test
  void closesByKeyAndWhenTheServerChanges() throws Exception {
    for (String key : List.of("ENTER", "ESCAPE")) {
      JPopupMenu picker = openPicker();
      onEdt(
          () -> {
            JComponent root = (JComponent) picker.getComponent(0);
            return press(root, JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT, key);
          });
      assertTrue(onEdt(() -> !picker.isVisible()), key);
    }

    JPopupMenu picker = openPicker();
    onEdt(
        () -> {
          panel.setServerId("oftc");
          return null;
        });
    assertTrue(onEdt(() -> !picker.isVisible()));
  }

  @Test
  void saysWhenThereAreNoChannels() throws Exception {
    open = List.of();
    logReadable = false;

    SwingUtilities.invokeLater(onEdt(() -> byTooltip(panel, "Choose channels"))::doClick);

    await(
        () ->
            List.of(Window.getWindows()).stream()
                .anyMatch(
                    w ->
                        w instanceof JDialog d
                            && d.isShowing()
                            && "Choose Channels".equals(d.getTitle())));
    assertTrue(onEdt(() -> hasLabel(panel, "No channel names available yet for this server.")));
  }

  private JPopupMenu openPicker() throws Exception {
    onEdt(() -> click(byTooltip(panel, "Choose channels")));
    await(() -> MenuSelectionManager.defaultManager().getSelectedPath().length > 0);
    return onEdt(() -> (JPopupMenu) MenuSelectionManager.defaultManager().getSelectedPath()[0]);
  }

  private JTextField channelField() {
    // The match mode sits just after its field.
    Container row = mode.getParent();
    return (JTextField) row.getComponent(row.getComponentZOrder(mode) - 1);
  }

  private static <E> List<String> rows(JList<E> list) {
    List<String> rows = new ArrayList<>();
    for (int i = 0; i < list.getModel().getSize(); i++) {
      JCheckBox box =
          (JCheckBox)
              list.getCellRenderer()
                  .getListCellRendererComponent(
                      list, list.getModel().getElementAt(i), i, false, false);
      rows.add((box.isSelected() ? "[x] " : "[ ] ") + box.getText());
    }
    return rows;
  }

  private static boolean has(JComboBox<?> combo, Object item) {
    return IntStream.range(0, combo.getItemCount()).anyMatch(i -> item.equals(combo.getItemAt(i)));
  }

  private static boolean hasLabel(Container parent, String text) {
    return search(parent, JLabel.class, l -> text.equals(l.getText())) != null;
  }

  private static Object setText(JTextField field, String text) {
    field.setText(text);
    return null;
  }

  private static Object click(AbstractButton button) {
    assertTrue(button.isEnabled(), "The button is disabled");
    button.doClick();
    return null;
  }

  private static Object click(JList<?> list, int index) {
    Rectangle cell = list.getCellBounds(index, index);
    list.dispatchEvent(
        new MouseEvent(
            list,
            MouseEvent.MOUSE_PRESSED,
            0L,
            0,
            cell.x + 5,
            cell.y + 5,
            1,
            false,
            MouseEvent.BUTTON1));
    return null;
  }

  private static Object press(JComponent component, int condition, String key) {
    Object name = component.getInputMap(condition).get(KeyStroke.getKeyStroke(key));
    Action action = component.getActionMap().get(name);
    action.actionPerformed(new ActionEvent(component, ActionEvent.ACTION_PERFORMED, key));
    return null;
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

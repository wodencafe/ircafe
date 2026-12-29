package cafe.woden.ircclient.ui.channellist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.Predicate;
import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Uses the server list tab in a real window. */
class ServerChannelListFunctionalTest {

  private static final long TIMEOUT_MS = 15_000;

  private final ChannelListActions actions = mock(ChannelListActions.class);
  private ChannelListPanel panel;
  private JTable table;

  @BeforeEach
  void setUp() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless());
    onEdt(
        () -> {
          panel = new ChannelListPanel();
          panel.setActions(actions);
          panel.setServerId("libera");
          panel.setManagedChannels(
              "libera",
              List.of(
                  new ChannelListPanel.ManagedChannelRow("#joined", false, true),
                  new ChannelListPanel.ManagedChannelRow("#left", true, true)),
              ChannelListPanel.ManagedSortMode.CUSTOM);
          panel.beginList("libera", "");
          panel.appendEntry("libera", "#joined", 3, "");
          panel.appendEntry("libera", "#left", 2, "");
          panel.appendEntry("libera", "#new", 1, "Fresh");
          panel.endList("libera", "");
          table = find(panel, JTable.class, t -> t.getColumnCount() == 3);
          find(panel, JTabbedPane.class, t -> true).setSelectedIndex(1);
          JFrame frame = new JFrame("Channel list test");
          frame.add(panel);
          frame.setSize(900, 500);
          frame.setVisible(true);
          return null;
        });
    await(table::isShowing);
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
  void contextMenuOffersWhatFitsTheChannel() throws Exception {
    assertEquals("Select Channel", firstMenuItem(0).getText());
    assertEquals("Reconnect Channel", firstMenuItem(1).getText());
    JMenuItem join = firstMenuItem(2);
    assertEquals("Join Channel", join.getText());

    onEdt(() -> click(join));
    verify(actions).joinChannel("#new");
  }

  @Test
  void doubleClickingJoinsTheChannel() throws Exception {
    onEdt(() -> mouse(2, MouseEvent.MOUSE_CLICKED, 2, false, MouseEvent.BUTTON1));
    verify(actions).joinChannel("#new");
  }

  @Test
  void requestsTheFullListOnlyWhenConfirmed() throws Exception {
    JDialog declined = open("Run /list", "Run Full /LIST");
    onEdt(() -> click(button(declined, "No")));
    awaitClosed(declined);
    onEdt(() -> null);
    verify(actions, never()).runList();

    JDialog accepted = open("Run /list", "Run Full /LIST");
    onEdt(() -> click(button(accepted, "Yes")));
    verify(actions, timeout(TIMEOUT_MS)).runList();
  }

  @Test
  void searchingRunsTheCommandAndMarksTheListAsLoading() throws Exception {
    AbstractButton search = onEdt(() -> button(panel, "Run ALIS search"));
    JDialog dialog = open("Run ALIS search", "Run ALIS Search");
    onEdt(
        () -> {
          find(dialog, JTextField.class, JTextField::isEditable).setText("java");
          return click(button(dialog, "OK"));
        });
    awaitClosed(dialog);

    verify(actions, timeout(TIMEOUT_MS))
        .runListCommand(ChannelListPanel.buildAlisCommand("java", true));
    assertEquals(false, onEdt(search::isEnabled));
    assertEquals(0, onEdt(table::getRowCount));
  }

  @Test
  void showsDetailsOfTheSelectedChannel() throws Exception {
    onEdt(
        () -> {
          table.setRowSelectionInterval(2, 2);
          return null;
        });
    open("Channel details", "Channel Details - #new");
  }

  private JMenuItem firstMenuItem(int row) throws Exception {
    return onEdt(
        () -> {
          MenuSelectionManager.defaultManager().clearSelectedPath();
          mouse(row, MouseEvent.MOUSE_PRESSED, 1, true, MouseEvent.BUTTON3);
          MenuElement[] path = MenuSelectionManager.defaultManager().getSelectedPath();
          return (JMenuItem) ((JPopupMenu) path[0]).getComponent(0);
        });
  }

  private Object mouse(int row, int id, int clicks, boolean popup, int mouseButton) {
    Rectangle cell = table.getCellRect(row, 0, false);
    table.dispatchEvent(
        new MouseEvent(
            table,
            id,
            System.currentTimeMillis(),
            0,
            cell.x + 5,
            cell.y + 5,
            clicks,
            popup,
            mouseButton));
    return null;
  }

  private JDialog open(String buttonName, String title) throws Exception {
    // The window is modal, so opening it blocks this event until the window closes.
    AbstractButton opener =
        onEdt(
            () ->
                find(
                    panel,
                    AbstractButton.class,
                    b -> isNamed(b, buttonName) && b.isEnabled() && b.isShowing()));
    SwingUtilities.invokeLater(opener::doClick);
    return awaitDialog(d -> title.equals(d.getTitle()));
  }

  private static void awaitClosed(JDialog dialog) throws Exception {
    await(() -> !dialog.isDisplayable());
    // Whatever opened the window carries on in its own event, which ends before this one runs.
    onEdt(() -> null);
  }

  private static boolean isNamed(AbstractButton button, String name) {
    return name.equals(button.getText())
        || name.equals(button.getAccessibleContext().getAccessibleName());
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

  private static AbstractButton button(Container window, String name) {
    return find(window, AbstractButton.class, b -> isNamed(b, name));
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

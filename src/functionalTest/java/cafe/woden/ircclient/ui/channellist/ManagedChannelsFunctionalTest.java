package cafe.woden.ircclient.ui.channellist;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.Predicate;
import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Uses the managed channel controls that open a window. */
class ManagedChannelsFunctionalTest {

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
              List.of(new ChannelListPanel.ManagedChannelRow("#ircafe", false, true)),
              ChannelListPanel.ManagedSortMode.CUSTOM);
          table = find(panel, JTable.class, t -> t.getColumnCount() == 6);
          table.setRowSelectionInterval(0, 0);
          return null;
        });
  }

  @AfterEach
  void closeWindows() throws Exception {
    onEdt(
        () -> {
          for (Window window : Window.getWindows()) {
            if (window instanceof JDialog) window.dispose();
          }
          return null;
        });
  }

  @Test
  void addsTheChannelThatWasEntered() throws Exception {
    JDialog prompt = open("Add", "Add Channel");
    onEdt(
        () -> {
          find(prompt, JTextField.class, f -> true).setText(" #new ");
          return click(button(prompt, "OK"));
        });
    awaitClosed(prompt);
    verify(actions).addChannel("#new");
  }

  @Test
  void ignoresAnEntryThatIsNotAChannel() throws Exception {
    JDialog prompt = open("Add", "Add Channel");
    onEdt(
        () -> {
          find(prompt, JTextField.class, f -> true).setText("nickname");
          return click(button(prompt, "OK"));
        });
    awaitClosed(prompt);
    verify(actions, never()).addChannel(any());
  }

  @Test
  void closesTheSelectedChannelOnlyWhenConfirmed() throws Exception {
    JDialog declined = open("Close", "Close Channel");
    onEdt(() -> click(button(declined, "No")));
    awaitClosed(declined);
    verify(actions, never()).closeChannel(any());

    JDialog accepted = open("Close", "Close Channel");
    onEdt(() -> click(button(accepted, "Yes")));
    awaitClosed(accepted);
    verify(actions).closeChannel("#ircafe");
  }

  @Test
  void showsDetailsFromTheButtonAndByDoubleClicking() throws Exception {
    JDialog first = open("Channel details", "Channel Details - #ircafe");
    onEdt(
        () -> {
          first.dispose();
          return null;
        });

    SwingUtilities.invokeLater(
        () ->
            table.dispatchEvent(
                new MouseEvent(
                    table,
                    MouseEvent.MOUSE_CLICKED,
                    System.currentTimeMillis(),
                    0,
                    1,
                    1,
                    2,
                    false,
                    MouseEvent.BUTTON1)));
    awaitDialog(d -> d != first && "Channel Details - #ircafe".equals(d.getTitle()));
  }

  private JDialog open(String buttonName, String title) throws Exception {
    // The window is modal, so opening it blocks this event until the window closes.
    AbstractButton opener =
        onEdt(
            () -> find(panel, AbstractButton.class, b -> isNamed(b, buttonName) && b.isEnabled()));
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

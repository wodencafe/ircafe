package cafe.woden.ircclient.ui.channellist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.Predicate;
import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Opens the channel details window from the panel and follows what it shows. */
class ChannelDetailsWindowFunctionalTest {

  private static final String TITLE = "Channel Details - #ircafe";
  private static final long TIMEOUT_MS = 15_000;

  private final ChannelListActions actions = mock(ChannelListActions.class);
  private ChannelListPanel panel;
  private volatile boolean canEdit;

  @BeforeEach
  void setUp() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless());
    when(actions.topic("libera", "#ircafe")).thenReturn("Welcome");
    onEdt(
        () -> {
          panel = new ChannelListPanel();
          panel.setActions(actions);
          panel.setCanEditChannelModes((server, channel) -> canEdit);
          panel.setServerId("libera");
          setManaged(false, 12, 3);
          panel.setChannelModeSnapshot("libera", "#ircafe", "+nt", "");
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
  void showsAManagedChannel() throws Exception {
    JDialog window = open();

    assertEquals("libera", field(window, "Server"));
    assertEquals("#ircafe", field(window, "Channel"));
    assertEquals("Managed", field(window, "Source"));
    assertEquals("Connected", field(window, "State"));
    assertEquals("Enabled", field(window, "Auto-join"));
    assertEquals("12", field(window, "Users"));
    assertEquals("3", field(window, "Notifications"));
    assertEquals("+nt", field(window, "Modes"));
    assertTrue(
        hasArea(window, "+n blocks outside messages\n+t topic changes limited to operators"));
    assertTrue(hasArea(window, "Welcome"));
  }

  @Test
  void showsAChannelFromTheServerList() throws Exception {
    onEdt(
        () -> {
          panel.setManagedChannels("libera", List.of(), ChannelListPanel.ManagedSortMode.CUSTOM);
          panel.setChannelModeSnapshot("libera", "#ircafe", "", "");
          panel.appendEntry("libera", "#ircafe", 40, "Listed topic");
          return null;
        });
    when(actions.topic("libera", "#ircafe")).thenReturn("");

    JDialog window = open();

    assertEquals("Server /LIST", field(window, "Source"));
    assertEquals("40", field(window, "Users"));
    assertEquals("(Unknown)", field(window, "Modes"));
    assertTrue(hasArea(window, "Listed topic"));
  }

  @Test
  void followsChangesWhileItIsOpen() throws Exception {
    JDialog window = open();

    when(actions.topic("libera", "#ircafe")).thenReturn("New topic");
    canEdit = true;
    onEdt(
        () -> {
          panel.setChannelModeSnapshot("libera", "#IRCafe", "+m", "");
          setManaged(true, 0, 5);
          return null;
        });

    assertEquals("Disconnected", field(window, "State"));
    assertEquals("Unavailable while disconnected", field(window, "Users"));
    assertEquals("5", field(window, "Notifications"));
    assertEquals("+m", field(window, "Modes"));
    assertTrue(hasArea(window, "+m channel is moderated"));
    assertTrue(hasArea(window, "New topic"));
    assertTrue(onEdt(() -> button(window, "Set Modes...").isEnabled()));
    assertTrue(onEdt(() -> button(window, "Add ban").isEnabled()));
    assertFalse(onEdt(() -> button(window, "Edit ban").isEnabled()));
  }

  @Test
  void showsBansThatArriveForThisChannelOnly() throws Exception {
    JDialog window = open();
    JTable bans = onEdt(() -> find(window, JTable.class, table -> true));
    when(actions.banList(any(), any()))
        .thenReturn(
            new ChannelListPanel.BanListSnapshot(
                List.of(new ChannelListPanel.BanListEntryRow("*!*@bad", "alice", "today")), ""));

    onEdt(() -> refreshOpen("libera", "#other"));
    onEdt(() -> refreshOpen("oftc", "#ircafe"));
    assertEquals(0, onEdt(bans::getRowCount));

    onEdt(() -> refreshOpen("libera", "#IRCAFE"));
    assertEquals(1, onEdt(bans::getRowCount));
    assertTrue(hasArea(window, "Loaded 1 cached ban entry."));
  }

  @Test
  void sendsModeRequests() throws Exception {
    canEdit = true;
    JDialog window = open();

    onEdt(() -> click(button(window, "Refresh Modes")));
    verify(actions).refreshChannelModes("libera", "#ircafe");
    assertTrue(hasArea(window, "Requested MODE #ircafe ...\nWaiting for server response."));

    SwingUtilities.invokeLater(() -> button(window, "Set Modes...").doClick());
    JDialog prompt =
        awaitDialog(d -> d != window && search(d, JOptionPane.class, p -> true) != null);
    onEdt(
        () -> {
          JTextField input = find(prompt, JTextField.class, JTextField::isEditable);
          assertEquals("+nt", input.getText());
          input.setText(" +m ");
          return click(button(prompt, "OK"));
        });
    await(() -> hasArea(window, "Sent MODE #ircafe +m.\nWaiting for server response."));
    verify(actions).setChannelModes("libera", "#ircafe", "+m");
  }

  @Test
  void canBeClosedAndOpenedAgain() throws Exception {
    JDialog first = open();
    onEdt(() -> click(button(first, "Close")));
    await(() -> !first.isDisplayable());

    onEdt(
        () -> {
          panel.setChannelModeSnapshot("libera", "#ircafe", "+s", "");
          return null;
        });

    JDialog second = open();
    assertEquals("+s", field(second, "Modes"));
  }

  @Test
  void openingAgainReplacesTheOpenWindow() throws Exception {
    JDialog first = open();
    SwingUtilities.invokeLater(() -> panel.showChannelDetails("libera", "#ircafe"));
    JDialog second = awaitDialog(d -> d != first && TITLE.equals(d.getTitle()));

    assertFalse(onEdt(first::isDisplayable));
    onEdt(
        () -> {
          panel.setChannelModeSnapshot("libera", "#ircafe", "+i", "");
          return null;
        });
    assertEquals("+i", field(second, "Modes"));
  }

  private Object refreshOpen(String serverId, String channel) {
    panel.refreshOpenChannelDetails(serverId, channel);
    return null;
  }

  private void setManaged(boolean detached, int users, int notifications) {
    panel.setManagedChannels(
        "libera",
        List.of(
            new ChannelListPanel.ManagedChannelRow(
                "#ircafe", detached, true, users, notifications)),
        ChannelListPanel.ManagedSortMode.CUSTOM);
  }

  private JDialog open() throws Exception {
    // The window is modal, so opening it blocks this event until the window closes.
    SwingUtilities.invokeLater(() -> panel.showChannelDetails("libera", "#ircafe"));
    return awaitDialog(d -> TITLE.equals(d.getTitle()));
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

  private static String field(JDialog window, String label) throws Exception {
    return onEdt(
        () -> {
          JLabel found = find(window, JLabel.class, l -> label.equals(l.getText()));
          Container row = found.getParent();
          int next = row.getComponentZOrder(found) + 1;
          return ((JTextField) row.getComponent(next)).getText();
        });
  }

  private static boolean hasArea(JDialog window, String text) throws Exception {
    return onEdt(() -> search(window, JTextArea.class, a -> text.equals(a.getText())) != null);
  }

  private static AbstractButton button(Container window, String name) {
    return find(
        window,
        AbstractButton.class,
        b -> name.equals(b.getText()) || name.equals(b.getAccessibleContext().getAccessibleName()));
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

package cafe.woden.ircclient.ui.interceptors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.interceptors.api.InterceptorStorePort;
import cafe.woden.ircclient.model.InterceptorDefinition;
import cafe.woden.ircclient.model.InterceptorRule;
import cafe.woden.ircclient.model.InterceptorRuleMode;
import com.formdev.flatlaf.FlatClientProperties;
import io.reactivex.rxjava3.core.Flowable;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import javax.swing.AbstractButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Adds and edits trigger rules through the interceptor panel's dialog. */
class InterceptorRuleDialogFunctionalTest {

  private static final long TIMEOUT_MS = 15_000;
  private static final InterceptorRule EXISTING =
      new InterceptorRule(
          true,
          "Existing",
          "",
          InterceptorRuleMode.LIKE,
          "",
          InterceptorRuleMode.ALL,
          "",
          InterceptorRuleMode.ALL,
          "");

  private final InterceptorStorePort store = mock(InterceptorStorePort.class);
  private final AtomicReference<InterceptorDefinition> saved =
      new AtomicReference<>(
          new InterceptorDefinition(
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
              List.of(EXISTING)));
  private InterceptorPanel panel;
  private JTable rules;

  @BeforeEach
  void setUp() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless());
    when(store.changes()).thenReturn(Flowable.never());
    when(store.interceptor("libera", "int-1")).thenAnswer(inv -> saved.get());
    when(store.listHits(anyString(), anyString(), anyInt())).thenReturn(List.of());
    when(store.saveInterceptor(anyString(), any()))
        .thenAnswer(
            inv -> {
              saved.set(inv.getArgument(1));
              return true;
            });
    onEdt(
        () -> {
          panel = new InterceptorPanel(store);
          rules = find(panel, JTable.class, t -> "Why".equals(t.getColumnName(1)));
          JFrame frame = new JFrame("Interceptor rule test");
          frame.add(panel);
          frame.setSize(1000, 700);
          frame.setVisible(true);
          panel.setInterceptorTarget("libera", "int-1");
          return null;
        });
    await(() -> rules.getRowCount() == 1 && rules.isEnabled());
    onEdt(
        () -> {
          JTabbedPane tabs = find(panel, JTabbedPane.class, t -> true);
          for (int i = 0; i < tabs.getTabCount() && !rules.isShowing(); i++) {
            tabs.setSelectedIndex(i);
          }
          return null;
        });
  }

  @AfterEach
  void tearDown() throws Exception {
    onEdt(
        () -> {
          if (panel != null) panel.close();
          for (Window window : Window.getWindows()) window.dispose();
          return null;
        });
  }

  @Test
  void addedRuleIsSavedAndSelected() throws Exception {
    JDialog dialog = openDialog("Add trigger rule", "Add Trigger Rule");
    onEdt(
        () -> {
          find(dialog, JTextField.class, f -> "Rule 2".equals(f.getText())).setText("Greetings");
          click(box(dialog, "Any Message"));
          click(box(dialog, "Message"));
          click(box(dialog, "Join"));
          field(dialog, "Message pattern").setText("hello");
          combo(dialog, 1).setSelectedItem(InterceptorRuleMode.GLOB);
          field(dialog, "Nick pattern").setText("al*");
          return null;
        });
    press(dialog, "OK");

    assertEquals(
        List.of(
            EXISTING,
            new InterceptorRule(
                true,
                "Greetings",
                "message,join",
                InterceptorRuleMode.LIKE,
                "hello",
                InterceptorRuleMode.GLOB,
                "al*",
                InterceptorRuleMode.ALL,
                "")),
        saved.get().rules());
    assertEquals("Greetings", onEdt(() -> rules.getValueAt(rules.getSelectedRow(), 1)));
  }

  @Test
  void ctcpHelperFillsInTheEventAndPattern() throws Exception {
    onEdt(
        () -> {
          rules.setRowSelectionInterval(0, 0);
          return null;
        });
    JDialog dialog = openDialog("Edit selected trigger rule", "Edit Trigger Rule");
    AbstractButton apply = onEdt(() -> byTooltip(dialog, "Apply CTCP"));
    assertFalse(onEdt(apply::isEnabled));
    onEdt(
        () -> {
          click(box(dialog, "Any Message"));
          click(box(dialog, "Notice"));
          click(box(dialog, "CTCP"));
          field(dialog, "CTCP command").setText("version");
          field(dialog, "Optional CTCP value").setText("x");
          return click(apply);
        });

    assertEquals("VERSION x", onEdt(() -> field(dialog, "Message pattern").getText()));
    assertFalse(onEdt(() -> box(dialog, "Notice").isSelected()));
    assertFalse(onEdt(() -> field(dialog, "Message pattern").isEnabled()));
    press(dialog, "OK");
    InterceptorRule rule = saved.get().rules().getFirst();
    assertEquals("ctcp", rule.eventTypesCsv());
    assertEquals("VERSION x", rule.messagePattern());
  }

  @Test
  void ctcpHelperNeedsACommand() throws Exception {
    JDialog dialog = openDialog("Add trigger rule", "Add Trigger Rule");
    AbstractButton apply =
        onEdt(
            () -> {
              click(box(dialog, "Any Message"));
              click(box(dialog, "CTCP"));
              return byTooltip(dialog, "Apply CTCP");
            });
    SwingUtilities.invokeLater(apply::doClick);

    press(awaitDialog(d -> "CTCP Helper".equals(d.getTitle())), "OK");
    press(dialog, "Cancel");
    assertEquals(List.of(EXISTING), saved.get().rules());
  }

  @Test
  void ruleWithoutEventTypesCanBeCorrected() throws Exception {
    JDialog dialog = openDialog("Add trigger rule", "Add Trigger Rule");
    onEdt(
        () -> {
          find(dialog, JTextField.class, f -> "Rule 2".equals(f.getText())).setText("Greetings");
          return click(box(dialog, "Any Message"));
        });
    pressWithoutEventTypes(dialog);
    assertEquals(List.of(EXISTING), saved.get().rules());

    JDialog again = awaitDialog(d -> "Add Trigger Rule".equals(d.getTitle()));
    onEdt(() -> click(box(again, "Join")));
    press(again, "OK");

    InterceptorRule rule = saved.get().rules().getLast();
    assertEquals("Greetings", rule.label());
    assertEquals("join", rule.eventTypesCsv());
  }

  @Test
  void ruleWithoutEventTypesCanBeCancelled() throws Exception {
    JDialog dialog = openDialog("Add trigger rule", "Add Trigger Rule");
    onEdt(() -> click(box(dialog, "Any Message")));
    pressWithoutEventTypes(dialog);

    press(awaitDialog(d -> "Add Trigger Rule".equals(d.getTitle())), "Cancel");
    assertEquals(List.of(EXISTING), saved.get().rules());
    assertEquals(1, onEdt(rules::getRowCount));
  }

  /** Presses OK, then closes the warning, which leaves the rule's dialog opening again. */
  private static void pressWithoutEventTypes(JDialog dialog) throws Exception {
    AbstractButton ok =
        onEdt(() -> find(dialog, AbstractButton.class, b -> "OK".equals(b.getText())));
    SwingUtilities.invokeLater(ok::doClick);
    press(awaitDialog(d -> "Event Types Required".equals(d.getTitle())), "OK");
  }

  private JDialog openDialog(String buttonTooltip, String title) throws Exception {
    AbstractButton opener = onEdt(() -> byTooltip(panel, buttonTooltip));
    SwingUtilities.invokeLater(opener::doClick);
    return awaitDialog(d -> title.equals(d.getTitle()));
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

  private static JCheckBox box(Container window, String text) {
    return find(window, JCheckBox.class, b -> text.equals(b.getText()));
  }

  private static JTextField field(Container window, String placeholder) {
    return find(
        window,
        JTextField.class,
        f -> placeholder.equals(f.getClientProperty(FlatClientProperties.PLACEHOLDER_TEXT)));
  }

  /** Returns the message, nick or hostmask mode, counted from 0. */
  private static JComboBox<?> combo(Container window, int index) {
    int[] skip = {index};
    return find(window, JComboBox.class, c -> skip[0]-- == 0);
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

package cafe.woden.ircclient.ui.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.ActiveTargetPort;
import cafe.woden.ircclient.app.core.ApplicationShutdownCoordinator;
import cafe.woden.ircclient.config.api.MemoryUsageRuntimeConfigPort;
import cafe.woden.ircclient.diagnostics.api.RuntimeJfrPort;
import cafe.woden.ircclient.ui.bus.ActiveInputRouter;
import cafe.woden.ircclient.ui.chat.ChatDockable;
import cafe.woden.ircclient.ui.ignore.IgnoreListDialog;
import cafe.woden.ircclient.ui.nickcolors.NickColorOverridesDialog;
import cafe.woden.ircclient.ui.servers.ServerDialogs;
import cafe.woden.ircclient.ui.servertree.ServerTreeDockable;
import cafe.woden.ircclient.ui.settings.PreferencesDialog;
import cafe.woden.ircclient.ui.settings.UiSettingsBus;
import cafe.woden.ircclient.ui.settings.UiSettingsTestFixtures;
import cafe.woden.ircclient.ui.settings.memory.MemoryUsageDisplayMode;
import cafe.woden.ircclient.ui.settings.theme.ThemeManager;
import cafe.woden.ircclient.ui.settings.theme.ThemeSelectionDialog;
import cafe.woden.ircclient.ui.settings.theme.spi.ThemeOption;
import cafe.woden.ircclient.ui.userlist.UserListDockable;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.Predicate;
import javax.swing.AbstractAction;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JPopupMenu;
import javax.swing.JProgressBar;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Uses the menu bar's memory display in a real window. */
class AppMenuBarMemoryFunctionalTest {

  private static final long TIMEOUT_MS = 15_000;

  private final MemoryUsageRuntimeConfigPort runtimeConfig =
      mock(MemoryUsageRuntimeConfigPort.class);
  private final RuntimeJfrPort jfr = mock(RuntimeJfrPort.class);
  private final UiSettingsBus settingsBus =
      UiSettingsTestFixtures.bus(UiSettingsTestFixtures.defaultSettings());
  private JFrame frame;
  private AppMenuBar menuBar;

  @BeforeEach
  void setUp() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless());
    onEdt(
        () -> {
          menuBar = newMenuBar();
          frame = new JFrame("Memory display test");
          frame.setJMenuBar(menuBar);
          frame.setSize(1100, 400);
          frame.setVisible(true);
          return null;
        });
    await(menuBar::isShowing);
  }

  @AfterEach
  void tearDown() throws Exception {
    onEdt(
        () -> {
          MenuSelectionManager.defaultManager().clearSelectedPath();
          for (Window window : Window.getWindows()) window.dispose();
          return null;
        });
  }

  @Test
  void contextMenuChangesAndSavesTheDisplayMode() throws Exception {
    onEdt(() -> click(menuItem(MemoryUsageDisplayMode.INDICATOR.toString())));

    assertEquals(
        MemoryUsageDisplayMode.INDICATOR, onEdt(() -> settingsBus.get().memoryUsageDisplayMode()));
    verify(runtimeConfig).rememberMemoryUsageDisplayMode("indicator");
    assertTrue(onEdt(() -> search(menuBar, JProgressBar.class, Component::isShowing) != null));
    assertTrue(onEdt(() -> search(menuBar, JButton.class, Component::isShowing) == null));
    assertTrue(onEdt(() -> menuItem(MemoryUsageDisplayMode.INDICATOR.toString()).isSelected()));
  }

  @Test
  void moonModeShowsOnlyAnIcon() throws Exception {
    onEdt(() -> setMode(MemoryUsageDisplayMode.MOON));

    JButton moon = onEdt(() -> find(menuBar, JButton.class, Component::isShowing));
    assertTrue(onEdt(() -> moon.getIcon() != null && moon.getText() == null));
  }

  @Test
  void contextMenuChangesAndSavesTheRefreshInterval() throws Exception {
    onEdt(() -> click(menuItem("5 s")));

    assertEquals(5000, onEdt(() -> settingsBus.get().memoryUsageRefreshIntervalMs()));
    verify(runtimeConfig).rememberMemoryUsageRefreshIntervalMs(5000);
    assertTrue(onEdt(() -> menuItem("5 s").isSelected()));
  }

  @Test
  void customRefreshIntervalIsKeptWithinTheAllowedRange() throws Exception {
    AbstractButton custom = onEdt(() -> menuItem("Custom"));
    SwingUtilities.invokeLater(custom::doClick);
    JDialog prompt = awaitDialog(d -> search(d, JTextField.class, t -> true) != null);
    onEdt(
        () -> {
          find(prompt, JTextField.class, t -> true).setText("50");
          return click(find(prompt, AbstractButton.class, b -> "OK".equals(b.getText())));
        });

    verify(runtimeConfig, timeout(TIMEOUT_MS)).rememberMemoryUsageRefreshIntervalMs(250);
    assertEquals(250, onEdt(() -> settingsBus.get().memoryUsageRefreshIntervalMs()));
  }

  @Test
  void displayRefreshesOnlyWhileShowing() throws Exception {
    onEdt(
        () -> {
          settingsBus.set(settingsBus.get().withMemoryUsageRefreshIntervalMs(250));
          return null;
        });
    JButton memory = onEdt(this::memoryButton);
    onEdt(() -> setText(memory, "stale"));
    await(() -> !"stale".equals(memory.getText()));

    onEdt(
        () -> {
          frame.setVisible(false);
          return setText(memory, "stale");
        });
    Thread.sleep(800);
    assertEquals("stale", onEdt(memory::getText));

    onEdt(
        () -> {
          frame.setVisible(true);
          return null;
        });
    await(() -> !"stale".equals(memory.getText()));
  }

  @Test
  void detailsWindowShowsHeapUseAndTheJfrTools() throws Exception {
    when(jfr.statusReport()).thenReturn("recording is on");
    when(jfr.captureSnapshot()).thenReturn(new RuntimeJfrPort.SnapshotReport(null, "saved it"));
    JDialog details = openDetails();

    String text =
        onEdt(
            () ->
                find(
                        details,
                        JLabel.class,
                        l -> l.getText() != null && l.getText().contains("Used"))
                    .getText());
    assertTrue(text.matches(".*Used heap: [\\d.]+ MiB.*Usage: .*"), text);
    assertTrue(
        onEdt(
            () ->
                search(
                        details,
                        JComponent.class,
                        c -> "Heap usage gauge".equals(c.getToolTipText()))
                    != null));

    assertReport(details, "JFR Status", "recording is on");
    assertReport(details, "Capture JFR Snapshot", "saved it");

    onEdt(() -> click(button(details, "Close")));
    assertFalse(onEdt(details::isShowing));
  }

  @Test
  void hidingTheDisplayClosesTheDetailsWindow() throws Exception {
    JDialog details = openDetails();

    onEdt(() -> setMode(MemoryUsageDisplayMode.HIDDEN));

    assertFalse(onEdt(details::isShowing));
    assertTrue(onEdt(() -> search(menuBar, JButton.class, Component::isShowing) == null));

    onEdt(() -> setMode(MemoryUsageDisplayMode.LONG));
    assertTrue(onEdt(() -> memoryButton().getText().contains("GiB")));
  }

  @Test
  void removingTheMenuBarClosesTheDetailsWindow() throws Exception {
    JDialog details = openDetails();

    onEdt(
        () -> {
          frame.setJMenuBar(null);
          return null;
        });

    assertFalse(onEdt(details::isShowing));
  }

  private void assertReport(JDialog details, String buttonName, String report) throws Exception {
    AbstractButton opener = onEdt(() -> button(details, buttonName));
    SwingUtilities.invokeLater(opener::doClick);
    JDialog shown = awaitDialog(d -> buttonName.equals(d.getTitle()));
    assertEquals(report, onEdt(() -> find(shown, JTextArea.class, t -> true).getText()));
    onEdt(() -> click(button(shown, "OK")));
    await(() -> !shown.isDisplayable());
  }

  private JDialog openDetails() throws Exception {
    onEdt(() -> click(memoryButton()));
    return awaitDialog(d -> "JVM Memory".equals(d.getTitle()));
  }

  private JButton memoryButton() {
    return find(menuBar, JButton.class, Component::isShowing);
  }

  private Object setMode(MemoryUsageDisplayMode mode) {
    settingsBus.set(settingsBus.get().withMemoryUsageDisplayMode(mode));
    return null;
  }

  private static Object setText(JButton button, String text) {
    button.setText(text);
    return null;
  }

  /** Right-clicks the memory display and returns the item with this text from its menu. */
  private AbstractButton menuItem(String text) {
    MenuSelectionManager.defaultManager().clearSelectedPath();
    JComponent display =
        find(
            menuBar,
            JComponent.class,
            c -> c.isShowing() && (c instanceof JButton || c instanceof JProgressBar));
    display.dispatchEvent(
        new MouseEvent(
            display, MouseEvent.MOUSE_PRESSED, 0L, 0, 2, 2, 1, true, MouseEvent.BUTTON3));
    MenuElement[] path = MenuSelectionManager.defaultManager().getSelectedPath();
    JPopupMenu popup = (JPopupMenu) path[0];
    for (Component entry : popup.getComponents()) {
      if (!(entry instanceof JMenu submenu)) continue;
      for (Component item : submenu.getMenuComponents()) {
        if (item instanceof AbstractButton button && text.equals(button.getText())) return button;
      }
    }
    throw new AssertionError("No menu item " + text);
  }

  private AppMenuBar newMenuBar() {
    PreferencesDialog preferencesDialog = mock(PreferencesDialog.class);
    NickColorOverridesDialog nickColorOverridesDialog = mock(NickColorOverridesDialog.class);
    IgnoreListDialog ignoreListDialog = mock(IgnoreListDialog.class);
    ThemeSelectionDialog themeSelectionDialog = mock(ThemeSelectionDialog.class);
    ThemeManager themeManager = mock(ThemeManager.class);
    when(themeManager.featuredThemes()).thenReturn(new ThemeOption[0]);
    ServerDialogs serverDialogs = mock(ServerDialogs.class);
    ChatDockable chat = mock(ChatDockable.class);
    ServerTreeDockable serverTree = mock(ServerTreeDockable.class);
    UserListDockable users = mock(UserListDockable.class);
    ActiveInputRouter activeInputRouter = new ActiveInputRouter();
    ActiveTargetPort targetCoordinator = mock(ActiveTargetPort.class);
    ApplicationShutdownCoordinator shutdownCoordinator = mock(ApplicationShutdownCoordinator.class);

    AbstractAction noopAction =
        new AbstractAction("noop") {
          @Override
          public void actionPerformed(java.awt.event.ActionEvent e) {}
        };
    when(serverTree.moveNodeUpAction()).thenReturn(noopAction);
    when(serverTree.moveNodeDownAction()).thenReturn(noopAction);
    when(serverTree.closeNodeAction()).thenReturn(noopAction);

    return new AppMenuBar(
        preferencesDialog,
        nickColorOverridesDialog,
        ignoreListDialog,
        themeSelectionDialog,
        themeManager,
        settingsBus,
        runtimeConfig,
        null,
        null,
        null,
        null,
        jfr,
        serverDialogs,
        cafe.woden.ircclient.ui.localization.UiMessages.bundledDefaults(),
        null,
        chat,
        serverTree,
        users,
        activeInputRouter,
        targetCoordinator,
        shutdownCoordinator);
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
    return find(window, AbstractButton.class, b -> name.equals(b.getText()));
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

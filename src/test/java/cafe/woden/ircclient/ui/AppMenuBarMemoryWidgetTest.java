package cafe.woden.ircclient.ui;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.ActiveTargetPort;
import cafe.woden.ircclient.app.core.ApplicationShutdownCoordinator;
import cafe.woden.ircclient.diagnostics.internal.RuntimeJfrService;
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
import cafe.woden.ircclient.ui.shell.AppMenuBar;
import cafe.woden.ircclient.ui.userlist.UserListDockable;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.lang.reflect.InvocationTargetException;
import javax.swing.AbstractAction;
import javax.swing.JButton;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class AppMenuBarMemoryWidgetTest {

  @Test
  void longModeShowsGibUnits() throws Exception {
    onEdt(
        () -> {
          AppMenuBar menuBar = newMenuBar(MemoryUsageDisplayMode.LONG);

          JButton memoryButton = find(menuBar, JButton.class);
          String text = memoryButton.getText();
          assertTrue(text.contains("GiB"), "long mode should show memory in GiB");
        });
  }

  @Test
  void shortModeUsesPercentBadgeWithoutEllipsis() throws Exception {
    onEdt(
        () -> {
          AppMenuBar menuBar = newMenuBar(MemoryUsageDisplayMode.SHORT);

          JButton memoryButton = find(menuBar, JButton.class);
          assertTrue(memoryButton.isVisible());
          assertTrue(
              memoryButton.getText().matches("\\d+%|n/a"),
              "short mode should render as a compact percent badge");
          assertNotEquals("...", memoryButton.getText());

          Dimension pref = memoryButton.getPreferredSize();
          assertTrue(pref.height >= 20, "short mode badge should keep menu-bar height");
          assertTrue(pref.width >= 56, "short mode badge should remain legible");
        });
  }

  @Test
  void indicatorModeKeepsProgressBarHeightReadable() throws Exception {
    onEdt(
        () -> {
          AppMenuBar menuBar = newMenuBar(MemoryUsageDisplayMode.INDICATOR);

          JProgressBar indicator = find(menuBar, JProgressBar.class);
          assertTrue(indicator.isVisible());
          Dimension pref = indicator.getPreferredSize();
          assertTrue(pref.height >= 18, "indicator mode should not collapse vertically");
          assertTrue(pref.width >= 86, "indicator mode should keep percentage text readable");
        });
  }

  private static AppMenuBar newMenuBar(MemoryUsageDisplayMode mode) {
    PreferencesDialog preferencesDialog = mock(PreferencesDialog.class);
    NickColorOverridesDialog nickColorOverridesDialog = mock(NickColorOverridesDialog.class);
    IgnoreListDialog ignoreListDialog = mock(IgnoreListDialog.class);
    ThemeSelectionDialog themeSelectionDialog = mock(ThemeSelectionDialog.class);
    ThemeManager themeManager = mock(ThemeManager.class);
    when(themeManager.featuredThemes()).thenReturn(new ThemeOption[0]);
    UiSettingsBus settingsBus =
        UiSettingsTestFixtures.bus(UiSettingsTestFixtures.defaultSettings());
    RuntimeJfrService runtimeJfrService = mock(RuntimeJfrService.class);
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

    AppMenuBar menuBar =
        new AppMenuBar(
            preferencesDialog,
            nickColorOverridesDialog,
            ignoreListDialog,
            themeSelectionDialog,
            themeManager,
            settingsBus,
            null,
            null,
            null,
            null,
            null,
            runtimeJfrService,
            serverDialogs,
            cafe.woden.ircclient.ui.localization.UiMessages.bundledDefaults(),
            null,
            chat,
            serverTree,
            users,
            activeInputRouter,
            targetCoordinator,
            shutdownCoordinator);
    settingsBus.set(settingsBus.get().withMemoryUsageDisplayMode(mode));
    return menuBar;
  }

  private static <T extends Component> T find(Container parent, Class<T> type) {
    for (Component child : parent.getComponents()) {
      if (!child.isVisible()) continue;
      if (type.isInstance(child)) return type.cast(child);
      if (child instanceof Container container) {
        T found = find(container, type);
        if (found != null) return found;
      }
    }
    return null;
  }

  private static void onEdt(ThrowingRunnable r)
      throws InvocationTargetException, InterruptedException {
    if (SwingUtilities.isEventDispatchThread()) {
      try {
        r.run();
      } catch (Exception e) {
        throw new RuntimeException(e);
      }
      return;
    }
    SwingUtilities.invokeAndWait(
        () -> {
          try {
            r.run();
          } catch (Exception e) {
            throw new RuntimeException(e);
          }
        });
  }

  @FunctionalInterface
  private interface ThrowingRunnable {
    void run() throws Exception;
  }
}

package cafe.woden.ircclient.ui.shell;

import cafe.woden.ircclient.app.api.ActiveTargetPort;
import cafe.woden.ircclient.app.api.ApplicationShutdownPort;
import cafe.woden.ircclient.config.api.MemoryUsageRuntimeConfigPort;
import cafe.woden.ircclient.config.api.UiSettingsRuntimeConfigPort;
import cafe.woden.ircclient.config.properties.UiProperties;
import cafe.woden.ircclient.diagnostics.api.RuntimeJfrPort;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.notify.api.NotificationSoundPort;
import cafe.woden.ircclient.notify.api.PushyNotificationPort;
import cafe.woden.ircclient.ui.bus.ActiveInputRouter;
import cafe.woden.ircclient.ui.chat.ChatDockable;
import cafe.woden.ircclient.ui.icons.AppIcons;
import cafe.woden.ircclient.ui.icons.SvgIcons;
import cafe.woden.ircclient.ui.ignore.IgnoreListDialog;
import cafe.woden.ircclient.ui.input.MessageInputPanel;
import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.nickcolors.NickColorOverridesDialog;
import cafe.woden.ircclient.ui.servers.ServerDialogs;
import cafe.woden.ircclient.ui.servertree.ServerTreeDockable;
import cafe.woden.ircclient.ui.settings.PreferencesDialog;
import cafe.woden.ircclient.ui.settings.UiSettings;
import cafe.woden.ircclient.ui.settings.UiSettingsBus;
import cafe.woden.ircclient.ui.settings.theme.ThemeIdUtils;
import cafe.woden.ircclient.ui.settings.theme.ThemeManager;
import cafe.woden.ircclient.ui.settings.theme.ThemeSelectionDialog;
import cafe.woden.ircclient.ui.settings.theme.spi.ThemeOption;
import cafe.woden.ircclient.ui.tray.TrayNotificationService;
import cafe.woden.ircclient.ui.userlist.UserListDockable;
import cafe.woden.ircclient.ui.util.PopupMenuThemeSupport;
import java.awt.Dimension;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.beans.PropertyChangeListener;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import javax.swing.Box;
import javax.swing.ButtonGroup;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;
import org.jmolecules.architecture.layered.InterfaceLayer;
import org.springframework.context.annotation.Lazy;

@org.springframework.stereotype.Component
@InterfaceLayer
@Lazy
public class AppMenuBar extends JMenuBar {
  private static final String IRC_BOLD = String.valueOf((char) 0x02);
  private static final String IRC_COLOR = String.valueOf((char) 0x03);
  private static final String IRC_RESET = String.valueOf((char) 0x0F);
  private static final String IRC_REVERSE = String.valueOf((char) 0x16);
  private static final String IRC_ITALIC = String.valueOf((char) 0x1D);
  private static final String IRC_UNDERLINE = String.valueOf((char) 0x1F);
  private static final String[] IRC_COLOR_NAME_KEYS =
      new String[] {
        "app.menu.insert.color.name.white",
        "app.menu.insert.color.name.black",
        "app.menu.insert.color.name.navy",
        "app.menu.insert.color.name.green",
        "app.menu.insert.color.name.red",
        "app.menu.insert.color.name.maroon",
        "app.menu.insert.color.name.purple",
        "app.menu.insert.color.name.orange",
        "app.menu.insert.color.name.yellow",
        "app.menu.insert.color.name.lightGreen",
        "app.menu.insert.color.name.teal",
        "app.menu.insert.color.name.lightCyan",
        "app.menu.insert.color.name.lightBlue",
        "app.menu.insert.color.name.pink",
        "app.menu.insert.color.name.gray",
        "app.menu.insert.color.name.lightGray"
      };

  private final UiSettingsBus settingsBus;

  private final ThemeManager themeManager;
  private final ChatDockable chat;
  private final ServerTreeDockable serverTree;
  private final UserListDockable users;
  private final UiMessages messages;
  private final MemoryWidget memoryWidget;
  private final SideDockLayout dockLayout;
  private Consumer<UiSettings> uiSettingsListener;
  private PropertyChangeListener dccTransfersVisibilityListener;
  private PropertyChangeListener applicationRootVisibilityListener;
  private boolean externalListenersInstalled;

  public AppMenuBar(
      PreferencesDialog preferencesDialog,
      NickColorOverridesDialog nickColorOverridesDialog,
      IgnoreListDialog ignoreListDialog,
      ThemeSelectionDialog themeSelectionDialog,
      ThemeManager themeManager,
      UiSettingsBus settingsBus,
      MemoryUsageRuntimeConfigPort memoryUsageRuntimeConfig,
      UiSettingsRuntimeConfigPort uiSettingsRuntimeConfig,
      TrayNotificationService trayNotificationService,
      PushyNotificationPort pushyNotificationService,
      NotificationSoundPort notificationSoundService,
      RuntimeJfrPort runtimeJfrService,
      ServerDialogs serverDialogs,
      UiMessages messages,
      UiProperties uiProps,
      ChatDockable chat,
      ServerTreeDockable serverTree,
      UserListDockable users,
      ActiveInputRouter activeInputRouter,
      ActiveTargetPort targetCoordinator,
      ApplicationShutdownPort shutdownCoordinator) {

    this.settingsBus = settingsBus;
    this.themeManager = themeManager;
    this.chat = chat;
    this.serverTree = serverTree;
    this.users = users;
    this.messages = messages == null ? UiMessages.bundledDefaults() : messages;

    memoryWidget =
        new MemoryWidget(
            this.messages,
            settingsBus,
            memoryUsageRuntimeConfig,
            uiProps,
            runtimeJfrService,
            new MemoryWarningNotifier(
                this.messages,
                trayNotificationService,
                pushyNotificationService,
                notificationSoundService),
            this::menuRowHeightPx);

    dockLayout =
        new SideDockLayout(
            chat, serverTree, users, uiProps, this::syncDockAppearanceAfterLayoutReset);

    // File
    JMenu file = new JMenu(message("app.menu.file"));
    JMenuItem exit = new JMenuItem(message("app.menu.file.exit"));
    exit.setIcon(SvgIcons.action("exit", 16));
    exit.setDisabledIcon(SvgIcons.actionDisabled("exit", 16));
    exit.addActionListener(
        e -> {
          try {
            Window window = SwingUtilities.getWindowAncestor(this);
            if (window != null) {
              window.setVisible(false);
              window.dispose();
            }
          } catch (Exception ignored) {
          }
          shutdownCoordinator.shutdown();
        });
    file.add(exit);

    int menuMask = menuShortcutMask();

    // Edit
    JMenu edit = new JMenu(message("app.menu.edit"));
    JMenuItem undo = new JMenuItem(message("app.menu.edit.undo"));
    undo.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_Z, menuMask));
    undo.addActionListener(
        e -> {
          if (!insertIntoActiveInput(activeInputRouter, MessageInputPanel::undo)) {
            beep();
          }
        });

    JMenuItem redo = new JMenuItem(message("app.menu.edit.redo"));
    redo.setAccelerator(
        KeyStroke.getKeyStroke(KeyEvent.VK_Z, menuMask | InputEvent.SHIFT_DOWN_MASK));
    redo.addActionListener(
        e -> {
          if (!insertIntoActiveInput(activeInputRouter, MessageInputPanel::redo)) {
            beep();
          }
        });

    JMenuItem cut = new JMenuItem(message("app.menu.edit.cut"));
    cut.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_X, menuMask));
    cut.addActionListener(
        e -> {
          if (!insertIntoActiveInput(activeInputRouter, MessageInputPanel::cutSelection)) {
            beep();
          }
        });

    JMenuItem copy = new JMenuItem(message("app.menu.edit.copy"));
    copy.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_C, menuMask));
    copy.addActionListener(
        e -> {
          if (!insertIntoActiveInput(activeInputRouter, MessageInputPanel::copySelection)) {
            beep();
          }
        });

    JMenuItem paste = new JMenuItem(message("app.menu.edit.paste"));
    paste.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_V, menuMask));
    paste.addActionListener(
        e -> {
          if (!insertIntoActiveInput(activeInputRouter, MessageInputPanel::pasteFromClipboard)) {
            beep();
          }
        });

    JMenuItem delete = new JMenuItem(message("app.menu.edit.delete"));
    delete.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0));
    delete.addActionListener(
        e -> {
          if (!insertIntoActiveInput(activeInputRouter, MessageInputPanel::deleteForward)) {
            beep();
          }
        });

    JMenuItem selectAll = new JMenuItem(message("app.menu.edit.selectAll"));
    selectAll.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_A, menuMask));
    selectAll.addActionListener(
        e -> {
          if (!insertIntoActiveInput(activeInputRouter, MessageInputPanel::selectAllInput)) {
            beep();
          }
        });

    JMenuItem clearInput = new JMenuItem(message("app.menu.edit.clearInput"));
    clearInput.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_L, KeyEvent.CTRL_DOWN_MASK));
    clearInput.addActionListener(
        e -> {
          if (!insertIntoActiveInput(activeInputRouter, MessageInputPanel::clearInput)) {
            beep();
          }
        });

    JMenuItem findInCurrentBuffer = new JMenuItem(message("app.menu.edit.findInCurrentBuffer"));
    findInCurrentBuffer.setAccelerator(
        KeyStroke.getKeyStroke(KeyEvent.VK_F, KeyEvent.CTRL_DOWN_MASK));
    findInCurrentBuffer.addActionListener(e -> chat.openFindBar());

    JMenuItem findNext = new JMenuItem(message("app.menu.edit.findNext"));
    findNext.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_F3, 0));
    findNext.addActionListener(e -> chat.findNextInTranscript());

    JMenuItem findPrevious = new JMenuItem(message("app.menu.edit.findPrevious"));
    findPrevious.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_F3, InputEvent.SHIFT_DOWN_MASK));
    findPrevious.addActionListener(e -> chat.findPreviousInTranscript());

    JMenu commandHistory = new JMenu(message("app.menu.edit.commandHistory"));
    JMenuItem commandHistoryPrev = new JMenuItem(message("app.menu.edit.commandHistory.previous"));
    commandHistoryPrev.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_UP, 0));
    commandHistoryPrev.addActionListener(
        e -> {
          if (!insertIntoActiveInput(activeInputRouter, MessageInputPanel::historyPrev)) {
            beep();
          }
        });

    JMenuItem commandHistoryNext = new JMenuItem(message("app.menu.edit.commandHistory.next"));
    commandHistoryNext.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0));
    commandHistoryNext.addActionListener(
        e -> {
          if (!insertIntoActiveInput(activeInputRouter, MessageInputPanel::historyNext)) {
            beep();
          }
        });

    JMenuItem commandHistoryClear = new JMenuItem(message("app.menu.edit.commandHistory.clear"));
    commandHistoryClear.addActionListener(
        e -> {
          if (!insertIntoActiveInput(activeInputRouter, MessageInputPanel::clearCommandHistory)) {
            beep();
          }
        });

    commandHistory.add(commandHistoryPrev);
    commandHistory.add(commandHistoryNext);
    commandHistory.addSeparator();
    commandHistory.add(commandHistoryClear);

    edit.add(undo);
    edit.add(redo);
    edit.addSeparator();
    edit.add(cut);
    edit.add(copy);
    edit.add(paste);
    edit.add(delete);
    edit.add(selectAll);
    edit.addSeparator();
    edit.add(clearInput);
    edit.addSeparator();
    edit.add(findInCurrentBuffer);
    edit.add(findNext);
    edit.add(findPrevious);
    edit.addSeparator();
    edit.add(commandHistory);
    edit.addMenuListener(
        new MenuListener() {
          @Override
          public void menuSelected(MenuEvent e) {
            MessageInputPanel panel = activeInputPanel(activeInputRouter);
            boolean hasInput = panel != null;

            undo.setEnabled(hasInput && panel.canUndo());
            redo.setEnabled(hasInput && panel.canRedo());
            cut.setEnabled(hasInput && panel.canCut());
            copy.setEnabled(hasInput && panel.canCopy());
            paste.setEnabled(hasInput && panel.canPaste());
            delete.setEnabled(hasInput && panel.canDeleteForward());
            selectAll.setEnabled(hasInput && panel.canSelectAllInput());
            clearInput.setEnabled(hasInput && panel.canClearInput());

            commandHistory.setEnabled(hasInput && panel.isHistoryMenuEnabled());
            commandHistoryPrev.setEnabled(hasInput && panel.canHistoryPrev());
            commandHistoryNext.setEnabled(hasInput && panel.canHistoryNext());
            commandHistoryClear.setEnabled(hasInput && panel.canClearCommandHistory());

            findInCurrentBuffer.setEnabled(chat != null);
            findNext.setEnabled(chat != null);
            findPrevious.setEnabled(chat != null);
          }

          @Override
          public void menuDeselected(MenuEvent e) {}

          @Override
          public void menuCanceled(MenuEvent e) {}
        });

    // Insert
    JMenu insert = new JMenu(message("app.menu.insert"));
    JMenu formatting = new JMenu(message("app.menu.insert.formatting"));
    JMenu nickTarget = new JMenu(message("app.menu.insert.nickTarget"));

    JMenuItem insertBold = new JMenuItem(message("app.menu.insert.bold"));
    insertBold.addActionListener(
        e -> {
          if (!insertIntoActiveInput(
              activeInputRouter, panel -> panel.insertPrefixOrWrapSelection(IRC_BOLD, IRC_BOLD))) {
            beep();
          }
        });
    JMenuItem insertItalic = new JMenuItem(message("app.menu.insert.italic"));
    insertItalic.addActionListener(
        e -> {
          if (!insertIntoActiveInput(
              activeInputRouter,
              panel -> panel.insertPrefixOrWrapSelection(IRC_ITALIC, IRC_ITALIC))) {
            beep();
          }
        });
    JMenuItem insertUnderline = new JMenuItem(message("app.menu.insert.underline"));
    insertUnderline.addActionListener(
        e -> {
          if (!insertIntoActiveInput(
              activeInputRouter,
              panel -> panel.insertPrefixOrWrapSelection(IRC_UNDERLINE, IRC_UNDERLINE))) {
            beep();
          }
        });
    JMenuItem insertReverse = new JMenuItem(message("app.menu.insert.reverse"));
    insertReverse.addActionListener(
        e -> {
          if (!insertIntoActiveInput(
              activeInputRouter,
              panel -> panel.insertPrefixOrWrapSelection(IRC_REVERSE, IRC_REVERSE))) {
            beep();
          }
        });
    JMenuItem insertColor = new JMenuItem(message("app.menu.insert.color"));
    insertColor.addActionListener(
        e -> {
          MessageInputPanel panel = activeInputPanel(activeInputRouter);
          if (panel == null || !panel.isInputEditable()) {
            beep();
            return;
          }
          IrcColorSelection color = promptIrcColorSelection();
          if (color == null) return;

          boolean ok;
          if (color.foreground() == null) {
            ok = panel.insertTextAtCaret(IRC_COLOR);
          } else {
            ok = panel.insertPrefixOrWrapSelection(buildIrcColorPrefix(color), IRC_COLOR);
          }
          if (!ok) beep();
        });
    JMenuItem insertResetFormatting = new JMenuItem(message("app.menu.insert.resetFormatting"));
    insertResetFormatting.addActionListener(
        e -> {
          if (!insertIntoActiveInput(
              activeInputRouter, panel -> panel.insertTextAtCaret(IRC_RESET))) {
            beep();
          }
        });

    formatting.add(insertBold);
    formatting.add(insertItalic);
    formatting.add(insertUnderline);
    formatting.add(insertReverse);
    formatting.addSeparator();
    formatting.add(insertColor);
    formatting.add(insertResetFormatting);

    JMenuItem insertSelectedNick = new JMenuItem(message("app.menu.insert.selectedNick"));
    insertSelectedNick.addActionListener(
        e -> {
          String nick = resolveSelectedNick(users, targetCoordinator);
          if (nick.isEmpty()
              || !insertIntoActiveInput(
                  activeInputRouter, panel -> panel.insertTextAtCaret(nick))) {
            beep();
          }
        });
    JMenuItem insertCurrentChannel = new JMenuItem(message("app.menu.insert.currentChannel"));
    insertCurrentChannel.addActionListener(
        e -> {
          String channel = resolveCurrentChannel(targetCoordinator);
          if (channel.isEmpty()
              || !insertIntoActiveInput(
                  activeInputRouter, panel -> panel.insertTextAtCaret(channel))) {
            beep();
          }
        });
    JMenuItem insertCurrentServer = new JMenuItem(message("app.menu.insert.currentServer"));
    insertCurrentServer.addActionListener(
        e -> {
          String sid = resolveCurrentServerId(targetCoordinator);
          if (sid.isEmpty()
              || !insertIntoActiveInput(activeInputRouter, panel -> panel.insertTextAtCaret(sid))) {
            beep();
          }
        });

    nickTarget.add(insertSelectedNick);
    nickTarget.add(insertCurrentChannel);
    nickTarget.add(insertCurrentServer);

    insert.add(formatting);
    insert.add(nickTarget);
    insert.addMenuListener(
        new MenuListener() {
          @Override
          public void menuSelected(MenuEvent e) {
            MessageInputPanel panel = activeInputPanel(activeInputRouter);
            boolean editable = panel != null && panel.isInputEditable();
            formatting.setEnabled(editable);
            nickTarget.setEnabled(editable);
            insertSelectedNick.setEnabled(
                editable && !resolveSelectedNick(users, targetCoordinator).isEmpty());
            insertCurrentChannel.setEnabled(
                editable && !resolveCurrentChannel(targetCoordinator).isEmpty());
            insertCurrentServer.setEnabled(
                editable && !resolveCurrentServerId(targetCoordinator).isEmpty());
          }

          @Override
          public void menuDeselected(MenuEvent e) {}

          @Override
          public void menuCanceled(MenuEvent e) {}
        });

    // Settings
    JMenu settings = new JMenu(message("app.menu.settings"));

    JMenu themeMenu = new JMenu(message("app.menu.settings.theme"));
    ButtonGroup themeGroup = new ButtonGroup();
    Map<String, JRadioButtonMenuItem> themeItems = new LinkedHashMap<>();

    for (ThemeOption opt : themeManager.featuredThemes()) {
      if (opt == null) continue;
      JRadioButtonMenuItem item = new JRadioButtonMenuItem(opt.label());
      item.addActionListener(
          e -> applyThemeQuick(opt.id(), themeManager, settingsBus, uiSettingsRuntimeConfig));
      themeGroup.add(item);
      themeMenu.add(item);
      themeItems.put(opt.id(), item);
    }

    themeMenu.addSeparator();
    JMenuItem themeSelector = new JMenuItem(message("app.menu.settings.moreThemes"));
    themeSelector.setIcon(SvgIcons.action("theme", 16));
    themeSelector.setDisabledIcon(SvgIcons.actionDisabled("theme", 16));
    themeSelector.addActionListener(
        e -> {
          Window w = SwingUtilities.getWindowAncestor(this);
          themeSelectionDialog.open(w);
        });
    themeMenu.add(themeSelector);

    Runnable syncThemeChecks =
        () -> {
          String currentTheme =
              ThemeIdUtils.normalizeThemeId(
                  settingsBus.get() != null ? settingsBus.get().theme() : null);
          themeItems.forEach(
              (id, mi) -> mi.setSelected(ThemeIdUtils.normalizeThemeId(id).equals(currentTheme)));
        };
    syncThemeChecks.run();
    uiSettingsListener =
        current -> {
          syncThemeChecks.run();
          memoryWidget.applySettings(current);
        };

    settings.add(themeMenu);

    JMenuItem nickColors = new JMenuItem(message("app.menu.settings.nickColors"));
    nickColors.setIcon(SvgIcons.action("palette", 16));
    nickColors.setDisabledIcon(SvgIcons.actionDisabled("palette", 16));
    nickColors.addActionListener(
        e -> {
          Window w = SwingUtilities.getWindowAncestor(this);
          nickColorOverridesDialog.open(w);
        });

    JMenuItem prefs = new JMenuItem(message("app.menu.settings.preferences"));
    prefs.setIcon(SvgIcons.action("settings", 16));
    prefs.setDisabledIcon(SvgIcons.actionDisabled("settings", 16));
    prefs.addActionListener(
        e -> {
          Window w = SwingUtilities.getWindowAncestor(this);
          preferencesDialog.open(w);
        });

    JMenuItem ignoreLists = new JMenuItem(message("app.menu.settings.ignoreLists"));
    ignoreLists.setIcon(SvgIcons.action("ban", 16));
    ignoreLists.setDisabledIcon(SvgIcons.actionDisabled("ban", 16));
    ignoreLists.addActionListener(
        e -> {
          if (ignoreListDialog == null) return;
          Window w = SwingUtilities.getWindowAncestor(this);
          TargetRef t = (targetCoordinator == null) ? null : targetCoordinator.getActiveTarget();
          String sid =
              (t != null && t.serverId() != null && !t.serverId().isBlank())
                  ? t.serverId()
                  : (targetCoordinator == null
                      ? "default"
                      : targetCoordinator.safeStatusTarget().serverId());
          ignoreListDialog.open(w, sid);
        });
    settings.addSeparator();
    settings.add(nickColors);
    settings.add(prefs);
    settings.add(ignoreLists);

    // Window (placeholder for future docking helpers)
    JMenu window = new JMenu(message("app.menu.window"));

    JMenuItem reopenServersDock = new JMenuItem(message("app.menu.window.reopenServersDock"));
    reopenServersDock.setIcon(SvgIcons.action("dock-left", 16));
    reopenServersDock.setDisabledIcon(SvgIcons.actionDisabled("dock-left", 16));
    reopenServersDock.setAccelerator(
        KeyStroke.getKeyStroke(
            KeyEvent.VK_1, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK));
    reopenServersDock.addActionListener(
        e -> dockLayout.showServers(SwingUtilities.getWindowAncestor(this)));

    JMenuItem reopenUsersDock = new JMenuItem(message("app.menu.window.reopenUsersDock"));
    reopenUsersDock.setIcon(SvgIcons.action("dock-right", 16));
    reopenUsersDock.setDisabledIcon(SvgIcons.actionDisabled("dock-right", 16));
    reopenUsersDock.setAccelerator(
        KeyStroke.getKeyStroke(
            KeyEvent.VK_2, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK));
    reopenUsersDock.addActionListener(
        e -> dockLayout.showUsers(SwingUtilities.getWindowAncestor(this)));

    JMenuItem resetLayout = new JMenuItem(message("app.menu.window.resetDockLayout"));
    resetLayout.setIcon(SvgIcons.action("refresh", 16));
    resetLayout.setDisabledIcon(SvgIcons.actionDisabled("refresh", 16));
    resetLayout.setAccelerator(
        KeyStroke.getKeyStroke(
            KeyEvent.VK_0, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK));
    resetLayout.addActionListener(
        e -> dockLayout.resetToStartup(SwingUtilities.getWindowAncestor(this)));

    JMenuItem resetMainViewDock = new JMenuItem(message("app.menu.window.resetMainViewDock"));
    resetMainViewDock.setIcon(SvgIcons.action("refresh", 16));
    resetMainViewDock.setDisabledIcon(SvgIcons.actionDisabled("refresh", 16));
    resetMainViewDock.addActionListener(
        e -> dockLayout.restoreMainView(SwingUtilities.getWindowAncestor(this)));

    JCheckBoxMenuItem showChannelListNodes =
        new JCheckBoxMenuItem(message("app.menu.window.showChannelListNode"));
    showChannelListNodes.setSelected(true);
    showChannelListNodes.setEnabled(false);
    showChannelListNodes.setToolTipText(message("app.menu.window.showChannelListNode.tooltip"));

    JCheckBoxMenuItem showDccNodes =
        new JCheckBoxMenuItem(message("app.menu.window.showDccTransfersNode"));
    showDccNodes.setSelected(serverTree.isDccTransfersNodesVisible());
    showDccNodes.addActionListener(
        e -> serverTree.setDccTransfersNodesVisible(showDccNodes.isSelected()));
    dccTransfersVisibilityListener =
        evt -> showDccNodes.setSelected(Boolean.TRUE.equals(evt.getNewValue()));

    JMenu currentServerNodes = new JMenu(message("app.menu.window.currentServerNodes"));
    JCheckBoxMenuItem showServerNode =
        new JCheckBoxMenuItem(message("app.menu.window.showServerNode"));
    JCheckBoxMenuItem showNotificationsNodes =
        new JCheckBoxMenuItem(message("app.menu.window.showNotificationsNode"));
    JCheckBoxMenuItem showLogViewerNodes =
        new JCheckBoxMenuItem(message("app.menu.window.showLogViewerNode"));
    JCheckBoxMenuItem showMonitorNodes =
        new JCheckBoxMenuItem(message("app.menu.window.showMonitorNode"));
    JCheckBoxMenuItem showInterceptorsNodes =
        new JCheckBoxMenuItem(message("app.menu.window.showInterceptorsNode"));

    Runnable refreshCurrentServerNodeItems =
        () -> {
          String sid = resolveCurrentServerId(targetCoordinator);
          boolean hasServer = !sid.isBlank();

          showServerNode.setEnabled(hasServer);
          showNotificationsNodes.setEnabled(hasServer);
          showLogViewerNodes.setEnabled(hasServer);
          showMonitorNodes.setEnabled(hasServer);
          showInterceptorsNodes.setEnabled(hasServer);

          if (!hasServer) {
            showServerNode.setSelected(false);
            showNotificationsNodes.setSelected(false);
            showLogViewerNodes.setSelected(false);
            showMonitorNodes.setSelected(false);
            showInterceptorsNodes.setSelected(false);
            return;
          }

          showServerNode.setSelected(serverTree.isServerNodeVisibleForServer(sid));
          showNotificationsNodes.setSelected(serverTree.isNotificationsNodeVisibleForServer(sid));
          showLogViewerNodes.setSelected(serverTree.isLogViewerNodeVisibleForServer(sid));
          showMonitorNodes.setSelected(serverTree.isMonitorNodeVisibleForServer(sid));
          showInterceptorsNodes.setSelected(serverTree.isInterceptorsNodeVisibleForServer(sid));
        };

    showServerNode.addActionListener(
        e -> {
          String sid = resolveCurrentServerId(targetCoordinator);
          if (sid.isBlank()) return;
          serverTree.setServerNodeVisibleForServer(sid, showServerNode.isSelected());
        });

    showNotificationsNodes.addActionListener(
        e -> {
          String sid = resolveCurrentServerId(targetCoordinator);
          if (sid.isBlank()) return;
          serverTree.setNotificationsNodeVisibleForServer(sid, showNotificationsNodes.isSelected());
        });

    showLogViewerNodes.addActionListener(
        e -> {
          String sid = resolveCurrentServerId(targetCoordinator);
          if (sid.isBlank()) return;
          serverTree.setLogViewerNodeVisibleForServer(sid, showLogViewerNodes.isSelected());
        });

    showMonitorNodes.addActionListener(
        e -> {
          String sid = resolveCurrentServerId(targetCoordinator);
          if (sid.isBlank()) return;
          serverTree.setMonitorNodeVisibleForServer(sid, showMonitorNodes.isSelected());
        });

    showInterceptorsNodes.addActionListener(
        e -> {
          String sid = resolveCurrentServerId(targetCoordinator);
          if (sid.isBlank()) return;
          serverTree.setInterceptorsNodeVisibleForServer(sid, showInterceptorsNodes.isSelected());
        });

    currentServerNodes.add(showServerNode);
    currentServerNodes.add(showNotificationsNodes);
    currentServerNodes.add(showLogViewerNodes);
    currentServerNodes.add(showMonitorNodes);
    currentServerNodes.add(showInterceptorsNodes);
    currentServerNodes.addSeparator();
    currentServerNodes.add(showChannelListNodes);
    currentServerNodes.add(showDccNodes);

    JCheckBoxMenuItem showApplicationRoot =
        new JCheckBoxMenuItem(message("app.menu.window.showApplicationRoot"));
    showApplicationRoot.setSelected(serverTree.isApplicationRootVisible());
    showApplicationRoot.addActionListener(
        e -> serverTree.setApplicationRootVisible(showApplicationRoot.isSelected()));
    applicationRootVisibilityListener =
        evt -> showApplicationRoot.setSelected(Boolean.TRUE.equals(evt.getNewValue()));

    JMenuItem openSelectedNodeDock = new JMenuItem(message("app.menu.window.openSelectedNodeDock"));
    openSelectedNodeDock.setAccelerator(
        KeyStroke.getKeyStroke(
            KeyEvent.VK_O, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK));
    openSelectedNodeDock.addActionListener(e -> serverTree.openSelectedNodeInChatDock());

    window.add(reopenServersDock);
    window.add(reopenUsersDock);
    window.addSeparator();
    window.add(resetMainViewDock);
    window.add(resetLayout);
    window.addSeparator();
    window.add(currentServerNodes);
    window.add(showApplicationRoot);
    window.addSeparator();
    window.add(openSelectedNodeDock);
    window.addSeparator();

    // Node actions come from the server tree controller.
    // Enabled/disabled state updates automatically based on the tree selection.
    JMenuItem moveNodeUp = new JMenuItem(serverTree.moveNodeUpAction());
    moveNodeUp.setIcon(SvgIcons.action("arrow-up", 16));
    moveNodeUp.setDisabledIcon(SvgIcons.actionDisabled("arrow-up", 16));
    moveNodeUp.setAccelerator(
        KeyStroke.getKeyStroke(
            KeyEvent.VK_UP, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK));
    JMenuItem moveNodeDown = new JMenuItem(serverTree.moveNodeDownAction());
    moveNodeDown.setIcon(SvgIcons.action("arrow-down", 16));
    moveNodeDown.setDisabledIcon(SvgIcons.actionDisabled("arrow-down", 16));
    moveNodeDown.setAccelerator(
        KeyStroke.getKeyStroke(
            KeyEvent.VK_DOWN, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK));
    JMenuItem closeNode = new JMenuItem(serverTree.closeNodeAction());
    closeNode.setIcon(SvgIcons.action("close", 16));
    closeNode.setDisabledIcon(SvgIcons.actionDisabled("close", 16));
    closeNode.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_W, InputEvent.CTRL_DOWN_MASK));
    window.add(moveNodeUp);
    window.add(moveNodeDown);
    window.addSeparator();
    window.add(closeNode);

    window.addMenuListener(
        new MenuListener() {
          @Override
          public void menuSelected(MenuEvent e) {
            refreshCurrentServerNodeItems.run();
          }

          @Override
          public void menuDeselected(MenuEvent e) {}

          @Override
          public void menuCanceled(MenuEvent e) {}
        });

    // Servers
    JMenu servers = new JMenu(message("app.menu.servers"));
    JMenuItem addServer = new JMenuItem(message("app.menu.servers.add"));
    addServer.setIcon(SvgIcons.action("plus", 16));
    addServer.setDisabledIcon(SvgIcons.actionDisabled("plus", 16));
    addServer.addActionListener(
        e -> {
          Window w = SwingUtilities.getWindowAncestor(this);
          serverDialogs.openAddServer(w);
        });
    JMenuItem editServers = new JMenuItem(message("app.menu.servers.edit"));
    editServers.setIcon(SvgIcons.action("edit", 16));
    editServers.setDisabledIcon(SvgIcons.actionDisabled("edit", 16));
    editServers.addActionListener(
        e -> {
          Window w = SwingUtilities.getWindowAncestor(this);
          serverDialogs.openManageServers(w);
        });
    servers.add(addServer);
    servers.add(editServers);

    // Help
    JMenu help = new JMenu(message("app.menu.help"));
    JMenuItem about = new JMenuItem(message("app.menu.help.about"));
    about.setIcon(SvgIcons.action("info", 16));
    about.setDisabledIcon(SvgIcons.actionDisabled("info", 16));
    about.addActionListener(
        e ->
            javax.swing.JOptionPane.showMessageDialog(
                SwingUtilities.getWindowAncestor(this),
                message("app.menu.help.about.message"),
                message("app.menu.help.about.title"),
                javax.swing.JOptionPane.INFORMATION_MESSAGE,
                AppIcons.aboutIcon()));
    help.add(about);

    add(file);
    add(servers);
    add(edit);
    add(insert);
    add(settings);
    add(window);
    add(help);
    add(Box.createHorizontalGlue());
    add(memoryWidget);

    installMenuPopupThemeSync(file, servers, edit, insert, settings, window, help);
    installExternalListeners();
  }

  private void installExternalListeners() {
    if (externalListenersInstalled) return;
    if (settingsBus != null && uiSettingsListener != null) {
      settingsBus.addListener(uiSettingsListener);
    }
    if (serverTree != null) {
      if (dccTransfersVisibilityListener != null) {
        serverTree.addPropertyChangeListener(
            ServerTreeDockable.PROP_DCC_TRANSFERS_NODES_VISIBLE, dccTransfersVisibilityListener);
      }
      if (applicationRootVisibilityListener != null) {
        serverTree.addPropertyChangeListener(
            ServerTreeDockable.PROP_APPLICATION_ROOT_VISIBLE, applicationRootVisibilityListener);
      }
    }
    externalListenersInstalled = true;
  }

  private void uninstallExternalListeners() {
    if (!externalListenersInstalled) return;
    if (settingsBus != null && uiSettingsListener != null) {
      settingsBus.removeListener(uiSettingsListener);
    }
    if (serverTree != null) {
      if (dccTransfersVisibilityListener != null) {
        serverTree.removePropertyChangeListener(
            ServerTreeDockable.PROP_DCC_TRANSFERS_NODES_VISIBLE, dccTransfersVisibilityListener);
      }
      if (applicationRootVisibilityListener != null) {
        serverTree.removePropertyChangeListener(
            ServerTreeDockable.PROP_APPLICATION_ROOT_VISIBLE, applicationRootVisibilityListener);
      }
    }
    externalListenersInstalled = false;
  }

  private static void installMenuPopupThemeSync(JMenu... menus) {
    if (menus == null || menus.length == 0) return;
    for (JMenu menu : menus) {
      if (menu == null) continue;
      menu.addMenuListener(
          new MenuListener() {
            @Override
            public void menuSelected(MenuEvent e) {
              try {
                PopupMenuThemeSupport.prepareForDisplay(menu.getPopupMenu());
              } catch (Exception ignored) {
              }
            }

            @Override
            public void menuDeselected(MenuEvent e) {}

            @Override
            public void menuCanceled(MenuEvent e) {}
          });
    }
  }

  @Override
  public void addNotify() {
    super.addNotify();
    installExternalListeners();
  }

  @Override
  public void removeNotify() {
    uninstallExternalListeners();
    super.removeNotify();
  }

  private int menuRowHeightPx() {
    int menuHeight = 0;
    for (int i = 0; i < getMenuCount(); i++) {
      JMenu menu = getMenu(i);
      if (menu == null || !menu.isVisible()) continue;
      Dimension d = menu.getPreferredSize();
      if (d != null && d.height > menuHeight) {
        menuHeight = d.height;
      }
    }
    if (menuHeight <= 0) {
      Dimension pref = super.getPreferredSize();
      if (pref != null) {
        menuHeight = pref.height - getInsets().top - getInsets().bottom;
      }
    }
    return Math.max(20, menuHeight);
  }

  private void syncDockAppearanceAfterLayoutReset(Window root) {
    if (themeManager != null) {
      themeManager.applyAppearance(false);
      return;
    }

    for (Window w : Window.getWindows()) {
      if (w == null) continue;
      try {
        SwingUtilities.updateComponentTreeUI(w);
        w.invalidate();
        w.repaint();
      } catch (Exception ignored) {
      }
    }

    if (root != null) {
      try {
        SwingUtilities.updateComponentTreeUI(root);
        root.invalidate();
        root.repaint();
      } catch (Exception ignored) {
      }
    }
  }

  private MessageInputPanel activeInputPanel(ActiveInputRouter activeInputRouter) {
    if (activeInputRouter == null) return null;
    return activeInputRouter.active();
  }

  private static boolean insertIntoActiveInput(
      ActiveInputRouter activeInputRouter,
      java.util.function.Function<MessageInputPanel, Boolean> operation) {
    if (activeInputRouter == null || operation == null) return false;
    MessageInputPanel panel = activeInputRouter.active();
    if (panel == null) return false;
    try {
      return Boolean.TRUE.equals(operation.apply(panel));
    } catch (Exception ignored) {
      return false;
    }
  }

  private static String resolveSelectedNick(
      UserListDockable users, ActiveTargetPort targetCoordinator) {
    String nick = users == null ? "" : Objects.toString(users.selectedNick(), "").trim();
    if (!nick.isEmpty()) return nick;

    TargetRef at = targetCoordinator == null ? null : targetCoordinator.getActiveTarget();
    if (at != null && !at.isStatus() && !at.isUiOnly() && !at.isChannel()) {
      return Objects.toString(at.target(), "").trim();
    }
    return "";
  }

  private static String resolveCurrentChannel(ActiveTargetPort targetCoordinator) {
    TargetRef at = targetCoordinator == null ? null : targetCoordinator.getActiveTarget();
    if (at == null || !at.isChannel()) return "";
    return Objects.toString(at.target(), "").trim();
  }

  private static String resolveCurrentServerId(ActiveTargetPort targetCoordinator) {
    TargetRef at = targetCoordinator == null ? null : targetCoordinator.getActiveTarget();
    String sid = at == null ? "" : Objects.toString(at.serverId(), "").trim();
    if (!sid.isEmpty()) return sid;

    if (targetCoordinator != null) {
      TargetRef status = targetCoordinator.safeStatusTarget();
      if (status != null) sid = Objects.toString(status.serverId(), "").trim();
    }
    return sid;
  }

  private IrcColorSelection promptIrcColorSelection() {
    Window owner = SwingUtilities.getWindowAncestor(this);

    String[] fgOptions = new String[IRC_COLOR_NAME_KEYS.length + 1];
    fgOptions[0] = message("app.menu.insert.color.clearColors");
    for (int i = 0; i < IRC_COLOR_NAME_KEYS.length; i++) {
      fgOptions[i + 1] = formatIrcColorOption(i);
    }

    String[] bgOptions = new String[IRC_COLOR_NAME_KEYS.length + 1];
    bgOptions[0] = message("app.menu.insert.color.noBackground");
    for (int i = 0; i < IRC_COLOR_NAME_KEYS.length; i++) {
      bgOptions[i + 1] = formatIrcColorOption(i);
    }

    JComboBox<String> fgCombo = new JComboBox<>(fgOptions);
    JComboBox<String> bgCombo = new JComboBox<>(bgOptions);
    fgCombo.setSelectedIndex(4 + 1); // red default
    bgCombo.setSelectedIndex(0);

    java.util.function.Consumer<Boolean> setBgEnabled =
        enabled -> {
          bgCombo.setEnabled(Boolean.TRUE.equals(enabled));
          if (!Boolean.TRUE.equals(enabled)) {
            bgCombo.setSelectedIndex(0);
          }
        };
    setBgEnabled.accept(true);
    fgCombo.addActionListener(e -> setBgEnabled.accept(fgCombo.getSelectedIndex() > 0));

    JPanel panel = new JPanel(new java.awt.GridLayout(0, 2, 8, 6));
    panel.add(new JLabel(message("app.menu.insert.color.foreground")));
    panel.add(fgCombo);
    panel.add(new JLabel(message("app.menu.insert.color.background")));
    panel.add(bgCombo);

    int result =
        JOptionPane.showConfirmDialog(
            owner != null ? owner : this,
            panel,
            message("app.menu.insert.color.title"),
            JOptionPane.OK_CANCEL_OPTION,
            JOptionPane.PLAIN_MESSAGE);
    if (result != JOptionPane.OK_OPTION) return null;

    Integer fg = fgCombo.getSelectedIndex() <= 0 ? null : (fgCombo.getSelectedIndex() - 1);
    Integer bg = bgCombo.getSelectedIndex() <= 0 ? null : (bgCombo.getSelectedIndex() - 1);
    if (fg == null) bg = null;
    return new IrcColorSelection(fg, bg);
  }

  private static String buildIrcColorPrefix(IrcColorSelection color) {
    if (color == null || color.foreground() == null) return IRC_COLOR;
    StringBuilder sb = new StringBuilder(8);
    sb.append(IRC_COLOR);
    sb.append(String.format(Locale.ROOT, "%02d", color.foreground()));
    if (color.background() != null) {
      sb.append(',').append(String.format(Locale.ROOT, "%02d", color.background()));
    }
    return sb.toString();
  }

  private String formatIrcColorOption(int idx) {
    if (idx < 0 || idx >= IRC_COLOR_NAME_KEYS.length) return "";
    return String.format(Locale.ROOT, "%02d %s", idx, message(IRC_COLOR_NAME_KEYS[idx]));
  }

  private String message(String code, Object... args) {
    return messages.text(code, args);
  }

  private static int menuShortcutMask() {
    try {
      return Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
    } catch (Exception ignored) {
      return InputEvent.CTRL_DOWN_MASK;
    }
  }

  private static void beep() {
    try {
      Toolkit.getDefaultToolkit().beep();
    } catch (Exception ignored) {
    }
  }

  private record IrcColorSelection(Integer foreground, Integer background) {}

  private static void applyThemeQuick(
      String themeId,
      ThemeManager themeManager,
      UiSettingsBus settingsBus,
      UiSettingsRuntimeConfigPort runtimeConfig) {
    String next = ThemeIdUtils.normalizeThemeId(themeId);
    UiSettings cur = settingsBus != null ? settingsBus.get() : null;
    if (cur == null) return;

    if (!ThemeIdUtils.normalizeThemeId(cur.theme()).equals(next)) {
      UiSettings updated = cur.withTheme(next);
      settingsBus.set(updated);
      if (runtimeConfig != null) {
        runtimeConfig.rememberUiSettings(
            updated.theme(), updated.chatFontFamily(), updated.chatFontSize());
      }
      if (themeManager != null) {
        themeManager.applyTheme(next);
      }
    }
  }
}

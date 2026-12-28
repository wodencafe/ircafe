package cafe.woden.ircclient.ui.shell;

import cafe.woden.ircclient.config.api.MemoryUsageRuntimeConfigPort;
import cafe.woden.ircclient.config.properties.UiProperties;
import cafe.woden.ircclient.diagnostics.api.RuntimeJfrPort;
import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.settings.UiSettings;
import cafe.woden.ircclient.ui.settings.UiSettingsBus;
import cafe.woden.ircclient.ui.settings.memory.MemoryUsageDisplayMode;
import cafe.woden.ircclient.ui.util.PopupMenuThemeSupport;
import cafe.woden.ircclient.ui.util.UiColorKeys;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.FontMetrics;
import java.awt.Insets;
import java.awt.event.HierarchyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Objects;
import java.util.function.IntSupplier;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JProgressBar;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.border.Border;

/** Shows heap use in the menu bar, with a menu to change how and a window with details. */
final class MemoryWidget extends JPanel {

  private static final int DEFAULT_REFRESH_INTERVAL_MS = 1000;
  private static final int MIN_REFRESH_INTERVAL_MS = 250;
  private static final int MAX_REFRESH_INTERVAL_MS = 60_000;
  private static final int[] REFRESH_INTERVAL_PRESETS_MS =
      new int[] {2000, 5000, 10_000, 30_000, 60_000};
  private static final int MOON_ICON_SIZE = 16;

  private final UiMessages messages;
  private final UiSettingsBus settingsBus;
  private final MemoryUsageRuntimeConfigPort runtimeConfig;
  private final UiProperties uiProps;
  private final RuntimeJfrPort jfr;
  private final MemoryWarningNotifier warning;
  private final IntSupplier rowHeightPx;

  private final JButton button = new JButton();
  private final JButton moonButton = new JButton();
  private final JProgressBar indicator = new JProgressBar(0, 100);
  private final JPopupMenu modePopup = new JPopupMenu();
  private final Timer timer = new Timer(DEFAULT_REFRESH_INTERVAL_MS, e -> refresh());
  private MemoryUsageDisplayMode displayMode = MemoryUsageDisplayMode.LONG;
  private int refreshIntervalMs = DEFAULT_REFRESH_INTERVAL_MS;
  private final Border buttonDefaultBorder;
  private final Insets buttonDefaultMargin;
  private final boolean buttonDefaultContentAreaFilled;
  private final boolean buttonDefaultOpaque;
  private MemoryDialog dialog;

  /**
   * @param settingsBus where display choices are read and saved, or null to only keep them here
   * @param runtimeConfig remembers display choices between runs, or null
   * @param uiProps startup defaults, or null
   * @param jfr the flight recorder tools in the details window, or null if unavailable
   * @param rowHeightPx how tall the menu bar's row is, to fit in with it
   */
  MemoryWidget(
      UiMessages messages,
      UiSettingsBus settingsBus,
      MemoryUsageRuntimeConfigPort runtimeConfig,
      UiProperties uiProps,
      RuntimeJfrPort jfr,
      MemoryWarningNotifier warning,
      IntSupplier rowHeightPx) {
    super(new FlowLayout(FlowLayout.RIGHT, 6, 0));
    this.messages = Objects.requireNonNull(messages, "messages");
    this.settingsBus = settingsBus;
    this.runtimeConfig = runtimeConfig;
    this.uiProps = uiProps;
    this.jfr = jfr;
    this.warning = Objects.requireNonNull(warning, "warning");
    this.rowHeightPx = Objects.requireNonNull(rowHeightPx, "rowHeightPx");

    button.setFocusable(false);
    button.setMargin(new Insets(1, 6, 1, 6));
    button.setToolTipText(message("app.menu.memory.detailsTooltip"));
    button.addActionListener(e -> openDialog());
    installContextMenuTrigger(button);
    buttonDefaultBorder = button.getBorder();
    Insets defaultMargin = button.getMargin();
    buttonDefaultMargin =
        defaultMargin == null
            ? new Insets(1, 6, 1, 6)
            : new Insets(
                defaultMargin.top, defaultMargin.left, defaultMargin.bottom, defaultMargin.right);
    buttonDefaultContentAreaFilled = button.isContentAreaFilled();
    buttonDefaultOpaque = button.isOpaque();

    moonButton.setFocusable(false);
    moonButton.setBorderPainted(false);
    moonButton.setContentAreaFilled(false);
    moonButton.setOpaque(false);
    moonButton.setMargin(new Insets(0, 4, 0, 4));
    moonButton.setToolTipText(message("app.menu.memory.detailsTooltip"));
    moonButton.addActionListener(e -> openDialog());
    installContextMenuTrigger(moonButton);

    indicator.setStringPainted(false);
    indicator.setFocusable(false);
    indicator.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    indicator.setPreferredSize(new Dimension(86, 18));
    indicator.setToolTipText(message("app.menu.memory.detailsTooltip"));
    indicator.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mouseClicked(MouseEvent e) {
            if (!SwingUtilities.isLeftMouseButton(e)) return;
            openDialog();
          }

          @Override
          public void mousePressed(MouseEvent e) {
            maybeShowModePopup(e);
          }

          @Override
          public void mouseReleased(MouseEvent e) {
            maybeShowModePopup(e);
          }
        });

    setOpaque(false);
    installContextMenuTrigger(this);
    add(button);
    add(indicator);
    add(moonButton);
    timer.setRepeats(true);
    buildModePopup();
    addHierarchyListener(this::onHierarchyChanged);

    applySettings(settingsBus != null ? settingsBus.get() : null);
  }

  /** Shows memory the way the settings ask, or the startup defaults if there are none. */
  void applySettings(UiSettings current) {
    applyDisplayMode(
        current != null
            ? current.memoryUsageDisplayMode()
            : MemoryUsageDisplayMode.fromToken(
                uiProps != null ? uiProps.memoryUsageDisplayMode() : null));
    applyRefreshIntervalMs(resolveRefreshIntervalMs(current));
    refresh();
  }

  @Override
  public void addNotify() {
    super.addNotify();
    updateButtonStyleForCurrentMode();
    updateButtonHeightForCurrentMode();
    updateIndicatorSizeForCurrentMode();
    updateTimerState();
  }

  @Override
  public void removeNotify() {
    timer.stop();
    warning.hideTooltip();
    if (dialog != null) {
      dialog.setVisible(false);
    }
    super.removeNotify();
  }

  private void applyDisplayMode(MemoryUsageDisplayMode mode) {
    displayMode = mode != null ? mode : MemoryUsageDisplayMode.LONG;

    switch (displayMode) {
      case LONG, SHORT -> {
        setVisible(true);
        button.setVisible(true);
        indicator.setVisible(false);
        moonButton.setVisible(false);
      }
      case INDICATOR -> {
        setVisible(true);
        button.setVisible(false);
        indicator.setVisible(true);
        moonButton.setVisible(false);
      }
      case MOON -> {
        setVisible(true);
        button.setVisible(false);
        indicator.setVisible(false);
        moonButton.setVisible(true);
      }
      case HIDDEN -> {
        setVisible(false);
        button.setVisible(false);
        indicator.setVisible(false);
        moonButton.setVisible(false);
      }
    }

    updateButtonStyleForCurrentMode();
    syncModePopupSelection();
    if (displayMode == MemoryUsageDisplayMode.HIDDEN) {
      if (dialog != null) dialog.setVisible(false);
      warning.hideTooltip();
    }
    updateTimerState();
    updateButtonHeightForCurrentMode();
    updateIndicatorSizeForCurrentMode();
    revalidate();
    repaint();
  }

  private void onHierarchyChanged(HierarchyEvent event) {
    if (event == null) return;
    long flags = event.getChangeFlags();
    if ((flags & (HierarchyEvent.DISPLAYABILITY_CHANGED | HierarchyEvent.SHOWING_CHANGED)) == 0L) {
      return;
    }
    updateTimerState();
  }

  private void updateTimerState() {
    if (displayMode == MemoryUsageDisplayMode.HIDDEN || !isDisplayable() || !isShowing()) {
      timer.stop();
      return;
    }
    if (!timer.isRunning()) {
      timer.start();
    }
  }

  private void refresh() {
    if (displayMode == MemoryUsageDisplayMode.HIDDEN) return;

    MemorySnapshot snapshot = MemorySnapshot.read();
    int percentUsed = snapshot.percentUsed();
    UiSettings currentSettings = settingsBus != null ? settingsBus.get() : null;
    int nearMaxPercent =
        currentSettings != null ? currentSettings.memoryUsageWarningNearMaxPercent() : 5;
    boolean isNearMax = snapshot.isNearMax(nearMaxPercent);

    String longText =
        snapshot.hasMax()
            ? message(
                "app.menu.memory.summary.withMax",
                MemorySnapshot.toGib(snapshot.usedBytes()),
                MemorySnapshot.toGib(snapshot.maxBytes()))
            : message(
                "app.menu.memory.summary.usedOnly", MemorySnapshot.toGib(snapshot.usedBytes()));
    String shortText =
        percentUsed < 0 ? message("app.menu.memory.short.unknown") : percentUsed + "%";
    String tooltip =
        snapshot.hasMax()
            ? message("app.menu.memory.tooltip.withPercent", longText, snapshot.usageText())
            : message("app.menu.memory.tooltip", longText);

    if (displayMode == MemoryUsageDisplayMode.LONG) {
      button.setText(longText);
    } else if (displayMode == MemoryUsageDisplayMode.SHORT) {
      button.setText(shortText);
    }
    updateButtonHeightForCurrentMode();
    button.setToolTipText(tooltip);

    if (percentUsed >= 0) {
      indicator.setIndeterminate(false);
      indicator.setValue(percentUsed);
      indicator.setStringPainted(true);
      indicator.setString(percentUsed + "%");
    } else {
      indicator.setIndeterminate(true);
      indicator.setStringPainted(false);
      indicator.setString(null);
    }
    updateIndicatorSizeForCurrentMode();
    indicator.setToolTipText(tooltip);
    updateMoonDisplay(snapshot, isNearMax);

    warning.update(snapshot, isNearMax, currentSettings, visibleComponent());

    if (dialog != null && dialog.isVisible()) {
      dialog.showSnapshot(snapshot);
    }
  }

  private void openDialog() {
    if (!SwingUtilities.isEventDispatchThread()) {
      SwingUtilities.invokeLater(this::openDialog);
      return;
    }
    if (displayMode == MemoryUsageDisplayMode.HIDDEN) return;
    if (dialog == null) {
      dialog = new MemoryDialog(getParent(), messages, jfr, this::refresh);
    }
    dialog.showSnapshot(MemorySnapshot.read());
    dialog.setLocationRelativeTo(SwingUtilities.getWindowAncestor(this));
    dialog.setVisible(true);
    dialog.toFront();
  }

  private void updateMoonDisplay(MemorySnapshot snapshot, boolean nearMax) {
    if (displayMode != MemoryUsageDisplayMode.MOON) return;
    MoonPhaseIcon.MoonPhase phase =
        MoonPhaseIcon.MoonPhase.forUsage(snapshot.usageRatio(), nearMax);
    moonButton.setIcon(new MoonPhaseIcon(phase, MOON_ICON_SIZE));
    moonButton.setText(null);
    moonButton.setPreferredSize(new Dimension(MOON_ICON_SIZE + 10, MOON_ICON_SIZE + 6));
  }

  private JComponent visibleComponent() {
    if (button.isVisible()) return button;
    if (indicator.isVisible()) return indicator;
    if (moonButton.isVisible()) return moonButton;
    return null;
  }

  private void updateButtonStyleForCurrentMode() {
    if (displayMode == MemoryUsageDisplayMode.SHORT) {
      Color border = javax.swing.UIManager.getColor(UiColorKeys.COMPONENT_BORDER_COLOR);
      if (border == null)
        border = javax.swing.UIManager.getColor(UiColorKeys.LABEL_DISABLED_FOREGROUND);
      if (border == null) border = new Color(120, 120, 120);
      button.setBorder(
          javax.swing.BorderFactory.createCompoundBorder(
              javax.swing.BorderFactory.createLineBorder(border),
              javax.swing.BorderFactory.createEmptyBorder(1, 8, 1, 8)));
      button.setMargin(new Insets(1, 8, 1, 8));
      button.setContentAreaFilled(false);
      button.setOpaque(false);
      return;
    }

    button.setBorder(buttonDefaultBorder);
    button.setMargin(
        new Insets(
            buttonDefaultMargin.top,
            buttonDefaultMargin.left,
            buttonDefaultMargin.bottom,
            buttonDefaultMargin.right));
    button.setContentAreaFilled(buttonDefaultContentAreaFilled);
    button.setOpaque(buttonDefaultOpaque);
  }

  private void updateButtonHeightForCurrentMode() {
    if (displayMode != MemoryUsageDisplayMode.SHORT) {
      button.setPreferredSize(null);
      button.setMinimumSize(null);
      button.setMaximumSize(null);
      return;
    }

    int barH = rowHeightPx.getAsInt();
    int width = shortButtonWidthPx();
    Dimension d = new Dimension(width, barH);
    button.setPreferredSize(d);
    button.setMinimumSize(d);
    button.setMaximumSize(d);
  }

  private int shortButtonWidthPx() {
    int width = 56;
    FontMetrics metrics = button.getFontMetrics(button.getFont());
    if (metrics == null) return width;
    width = Math.max(width, metrics.stringWidth("100%") + 22);
    String label = Objects.toString(button.getText(), "");
    if (!label.isBlank()) {
      width = Math.max(width, metrics.stringWidth(label) + 22);
    }
    return width;
  }

  private void updateIndicatorSizeForCurrentMode() {
    int barH = Math.max(18, rowHeightPx.getAsInt() - 2);
    int width = 86;
    FontMetrics metrics = indicator.getFontMetrics(indicator.getFont());
    if (metrics != null) {
      width = Math.max(width, metrics.stringWidth("100%") + 30);
    }
    Dimension d = new Dimension(width, barH);
    indicator.setPreferredSize(d);
    indicator.setMinimumSize(d);
  }

  private void buildModePopup() {
    modePopup.removeAll();

    JMenu modeMenu = new JMenu(message("app.menu.memory.displayMode"));
    ButtonGroup modeGroup = new ButtonGroup();
    for (MemoryUsageDisplayMode mode : MemoryUsageDisplayMode.values()) {
      JRadioButtonMenuItem item = new JRadioButtonMenuItem(mode.toString());
      item.putClientProperty("memoryMode", mode);
      item.addActionListener(e -> setDisplayModeFromUi(mode));
      modeGroup.add(item);
      modeMenu.add(item);
    }
    modePopup.add(modeMenu);

    JMenu refreshIntervalMenu = new JMenu(message("app.menu.memory.refreshInterval"));
    ButtonGroup refreshGroup = new ButtonGroup();
    for (int intervalMs : REFRESH_INTERVAL_PRESETS_MS) {
      JRadioButtonMenuItem item = new JRadioButtonMenuItem(formatRefreshIntervalLabel(intervalMs));
      item.putClientProperty("memoryRefreshIntervalMs", intervalMs);
      item.addActionListener(e -> setRefreshIntervalFromUi(intervalMs));
      refreshGroup.add(item);
      refreshIntervalMenu.add(item);
    }
    refreshIntervalMenu.addSeparator();
    JMenuItem customRefresh = new JMenuItem(message("app.menu.memory.customRefreshInterval"));
    customRefresh.addActionListener(e -> promptForCustomRefreshInterval());
    refreshIntervalMenu.add(customRefresh);
    modePopup.add(refreshIntervalMenu);
  }

  private void syncModePopupSelection() {
    syncModePopupSelection(modePopup.getComponents());
  }

  private void syncModePopupSelection(Component[] components) {
    if (components == null || components.length == 0) return;
    for (Component c : components) {
      if (c instanceof JMenu menu) {
        syncModePopupSelection(menu.getMenuComponents());
        continue;
      }
      if (!(c instanceof JRadioButtonMenuItem item)) continue;
      Object modeValue = item.getClientProperty("memoryMode");
      if (modeValue instanceof MemoryUsageDisplayMode mode) {
        item.setSelected(mode == displayMode);
        continue;
      }
      Object refreshValue = item.getClientProperty("memoryRefreshIntervalMs");
      if (refreshValue instanceof Integer refreshInterval) {
        item.setSelected(refreshInterval == refreshIntervalMs);
      }
    }
  }

  private static String formatRefreshIntervalLabel(int intervalMs) {
    int normalized = clampRefreshIntervalMs(intervalMs);
    if (normalized >= 1000 && normalized % 1000 == 0) {
      return (normalized / 1000) + " s";
    }
    return normalized + " ms";
  }

  private void promptForCustomRefreshInterval() {
    String initialValue = Integer.toString(refreshIntervalMs);
    String input =
        JOptionPane.showInputDialog(
            SwingUtilities.getWindowAncestor(this),
            message(
                "app.menu.memory.refreshInterval.prompt",
                MIN_REFRESH_INTERVAL_MS,
                MAX_REFRESH_INTERVAL_MS),
            initialValue);
    if (input == null) return;

    String trimmed = input.trim();
    if (trimmed.isEmpty()) return;

    int parsed;
    try {
      parsed = Integer.parseInt(trimmed);
    } catch (NumberFormatException ex) {
      JOptionPane.showMessageDialog(
          SwingUtilities.getWindowAncestor(this),
          message(
              "app.menu.memory.refreshInterval.invalid",
              MIN_REFRESH_INTERVAL_MS,
              MAX_REFRESH_INTERVAL_MS),
          message("app.menu.memory.refreshInterval.invalid.title"),
          JOptionPane.ERROR_MESSAGE);
      return;
    }
    setRefreshIntervalFromUi(parsed);
  }

  private void setDisplayModeFromUi(MemoryUsageDisplayMode mode) {
    if (mode == null) return;
    UiSettings current = settingsBus != null ? settingsBus.get() : null;
    if (current != null && settingsBus != null) {
      UiSettings updated = current.withMemoryUsageDisplayMode(mode);
      settingsBus.set(updated);
    } else {
      applyDisplayMode(mode);
      refresh();
    }
    if (runtimeConfig != null) {
      runtimeConfig.rememberMemoryUsageDisplayMode(mode.token());
    }
  }

  private void setRefreshIntervalFromUi(int intervalMs) {
    int normalized = clampRefreshIntervalMs(intervalMs);
    UiSettings current = settingsBus != null ? settingsBus.get() : null;
    if (current != null && settingsBus != null) {
      UiSettings updated = current.withMemoryUsageRefreshIntervalMs(normalized);
      settingsBus.set(updated);
    } else {
      applyRefreshIntervalMs(normalized);
      refresh();
    }
    if (runtimeConfig != null) {
      runtimeConfig.rememberMemoryUsageRefreshIntervalMs(normalized);
    }
  }

  private void applyRefreshIntervalMs(int intervalMs) {
    int normalized = clampRefreshIntervalMs(intervalMs);
    refreshIntervalMs = normalized;
    timer.setDelay(normalized);
    timer.setInitialDelay(normalized);
    syncModePopupSelection();
  }

  private int resolveRefreshIntervalMs(UiSettings current) {
    if (current != null) {
      return clampRefreshIntervalMs(current.memoryUsageRefreshIntervalMs());
    }
    int fallback =
        clampRefreshIntervalMs(
            uiProps != null && uiProps.memoryUsageRefreshIntervalMs() != null
                ? uiProps.memoryUsageRefreshIntervalMs()
                : DEFAULT_REFRESH_INTERVAL_MS);
    if (runtimeConfig != null) {
      return runtimeConfig.readMemoryUsageRefreshIntervalMs(fallback);
    }
    return fallback;
  }

  private static int clampRefreshIntervalMs(int intervalMs) {
    int value = intervalMs;
    if (value <= 0) value = DEFAULT_REFRESH_INTERVAL_MS;
    if (value < MIN_REFRESH_INTERVAL_MS) value = MIN_REFRESH_INTERVAL_MS;
    if (value > MAX_REFRESH_INTERVAL_MS) value = MAX_REFRESH_INTERVAL_MS;
    return value;
  }

  private void installContextMenuTrigger(JComponent component) {
    if (component == null) return;
    component.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mousePressed(MouseEvent e) {
            maybeShowModePopup(e);
          }

          @Override
          public void mouseReleased(MouseEvent e) {
            maybeShowModePopup(e);
          }
        });
  }

  private void maybeShowModePopup(MouseEvent e) {
    if (e == null || !e.isPopupTrigger()) return;
    if (!(e.getComponent() instanceof JComponent c)) return;
    syncModePopupSelection();
    PopupMenuThemeSupport.prepareForDisplay(modePopup);
    modePopup.show(c, e.getX(), e.getY());
  }

  private String message(String code, Object... args) {
    return messages.text(code, args);
  }
}

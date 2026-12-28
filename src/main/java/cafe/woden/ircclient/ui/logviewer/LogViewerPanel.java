package cafe.woden.ircclient.ui.logviewer;

import cafe.woden.ircclient.config.properties.ConfigPropertyKeys;
import cafe.woden.ircclient.logging.viewer.ChatLogViewerMatchMode;
import cafe.woden.ircclient.logging.viewer.ChatLogViewerQuery;
import cafe.woden.ircclient.logging.viewer.ChatLogViewerResult;
import cafe.woden.ircclient.logging.viewer.ChatLogViewerService;
import cafe.woden.ircclient.ui.icons.SvgIcons;
import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.util.CsvFile;
import cafe.woden.ircclient.ui.util.MigConstraints;
import cafe.woden.ircclient.ui.util.MigLayoutConstraints;
import cafe.woden.ircclient.ui.util.MigLayouts;
import cafe.woden.ircclient.util.VirtualThreads;
import com.formdev.flatlaf.FlatClientProperties;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Insets;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.time.Duration;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SpinnerDateModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Per-server log viewer panel backed by the chat log database.
 *
 * <p>Searches and exports are performed off the EDT.
 */
public final class LogViewerPanel extends JPanel implements AutoCloseable {

  private static final Logger log = LoggerFactory.getLogger(LogViewerPanel.class);
  private static final String VIEWER_BUTTON_SIZE_GROUP = "viewer-btn";
  private static final int CHANNEL_PICKER_LIMIT = 3000;
  private static final ChatLogViewerMatchMode[] TEXT_MATCH_MODES = {
    ChatLogViewerMatchMode.CONTAINS, ChatLogViewerMatchMode.GLOB, ChatLogViewerMatchMode.REGEX
  };
  private static final ChatLogViewerMatchMode[] CHANNEL_MATCH_MODES = {
    ChatLogViewerMatchMode.ANY,
    ChatLogViewerMatchMode.CONTAINS,
    ChatLogViewerMatchMode.GLOB,
    ChatLogViewerMatchMode.REGEX,
    ChatLogViewerMatchMode.LIST
  };

  private static final UiMessages MESSAGES = UiMessages.bundledDefaults();

  private final ChatLogViewerService service;
  private final java.util.function.Function<String, List<String>> openChannelsProvider;
  private final ExecutorService exec;
  private final boolean ownsExecutor;
  private final AtomicLong requestSeq = new AtomicLong(0);

  private Future<?> runningTask;

  private final JLabel title = new JLabel(message("logViewer.title"));
  private final JLabel subtitle = new JLabel(message("logViewer.subtitle.initial"));
  private final JLabel status = new JLabel(" ");
  private final JPanel north = new JPanel(new BorderLayout());
  private final JPanel footer = new JPanel(new BorderLayout());

  private final JTextField nickField = new JTextField();
  private final JComboBox<ChatLogViewerMatchMode> nickMode =
      new JComboBox<>(TEXT_MATCH_MODES.clone());
  private final JTextField messageField = new JTextField();
  private final JComboBox<ChatLogViewerMatchMode> messageMode =
      new JComboBox<>(TEXT_MATCH_MODES.clone());
  private final JTextField hostmaskField = new JTextField();
  private final JComboBox<ChatLogViewerMatchMode> hostmaskMode =
      new JComboBox<>(TEXT_MATCH_MODES.clone());
  private final JTextField channelField = new JTextField();
  private final JComboBox<ChatLogViewerMatchMode> channelMode =
      new JComboBox<>(CHANNEL_MATCH_MODES.clone());
  private final JButton channelListButton = new JButton(message("logViewer.button.pickChannels"));
  private final JCheckBox includeServerEvents =
      new JCheckBox(message("logViewer.option.serverEvents"));
  private final JCheckBox includeProtocolDetails =
      new JCheckBox(message("logViewer.option.protocolDebug"));
  private final JComboBox<DateRangePreset> datePreset = new JComboBox<>(DateRangePreset.values());

  private final JLabel fromLabel = new JLabel(message("logViewer.label.from"));
  private final JLabel toLabel = new JLabel(message("logViewer.label.to"));
  private final JSpinner fromSpinner;
  private final JSpinner toSpinner;
  private final JSpinner limitSpinner = new JSpinner(new SpinnerNumberModel(500, 10, 10_000, 10));

  private final JButton searchButton = new JButton(message("logViewer.button.search"));
  private final JButton resetButton = new JButton(message("logViewer.button.reset"));
  private final JButton exportButton = new JButton(message("logViewer.button.export"));
  private final JButton columnsButton = new JButton(message("logViewer.button.columns"));
  private final JPanel advancedPanel =
      new JPanel(
          MigLayouts.fillXWithHideMode(
              "2 18 0 0", 3, "[right][grow,fill][pref!][grow,fill]", "[]"));

  private final LogTable results = new LogTable(row -> LogRowDetailsDialog.show(this, row));
  private final LogChannelPicker channelPicker =
      new LogChannelPicker(
          channelListButton,
          this::applyPickedChannels,
          () -> status.setText(message("logViewer.channelPicker.status.any")));

  private volatile String serverId = "";

  private static String message(String code, Object... args) {
    return MESSAGES.text(code, args);
  }

  public LogViewerPanel(ChatLogViewerService service) {
    this(service, sid -> List.of());
  }

  public LogViewerPanel(
      ChatLogViewerService service,
      java.util.function.Function<String, List<String>> openChannelsProvider) {
    this(
        service,
        openChannelsProvider,
        VirtualThreads.newSingleThreadExecutor("ircafe-log-viewer"),
        true);
  }

  public LogViewerPanel(
      ChatLogViewerService service,
      java.util.function.Function<String, List<String>> openChannelsProvider,
      ExecutorService exec) {
    this(service, openChannelsProvider, exec, false);
  }

  private LogViewerPanel(
      ChatLogViewerService service,
      java.util.function.Function<String, List<String>> openChannelsProvider,
      ExecutorService exec,
      boolean ownsExecutor) {
    super(new BorderLayout());
    this.service = Objects.requireNonNull(service, "service");
    this.openChannelsProvider =
        (openChannelsProvider == null) ? sid -> List.of() : openChannelsProvider;
    this.exec = Objects.requireNonNull(exec, "exec");
    if (this.exec.isShutdown()) {
      throw new IllegalArgumentException("exec must be active");
    }
    this.ownsExecutor = ownsExecutor;

    Date now = new Date();
    Date dayAgo = new Date(Math.max(0L, now.getTime() - Duration.ofDays(1).toMillis()));
    fromSpinner = new JSpinner(new SpinnerDateModel(dayAgo, null, null, java.util.Calendar.MINUTE));
    toSpinner = new JSpinner(new SpinnerDateModel(now, null, null, java.util.Calendar.MINUTE));
    fromSpinner.setEditor(new JSpinner.DateEditor(fromSpinner, "yyyy-MM-dd HH:mm:ss"));
    toSpinner.setEditor(new JSpinner.DateEditor(toSpinner, "yyyy-MM-dd HH:mm:ss"));
    datePreset.setSelectedItem(DateRangePreset.ALL_TIME);

    buildHeader();
    add(north, BorderLayout.NORTH);
    JScrollPane scroll = new JScrollPane(results.component());
    scroll.setBorder(null);
    add(scroll, BorderLayout.CENTER);
    buildFilters();
    buildStatusBar();
    add(footer, BorderLayout.SOUTH);
    installListeners();
    refreshAvailability();
  }

  public void setServerId(String serverId) {
    String sid = Objects.toString(serverId, "").trim();
    if (Objects.equals(this.serverId, sid)) return;
    this.serverId = sid;
    channelPicker.hide();
    updateHeader();
    updateChannelFilterUi();
    results.setRows(List.of());
    updateButtons(false);
    if (!sid.isEmpty() && service.enabled()) {
      runSearch(true);
    }
  }

  @Override
  public void close() {
    requestSeq.incrementAndGet();
    Future<?> f = runningTask;
    if (f != null) {
      try {
        f.cancel(true);
      } catch (Exception ignored) {
      }
    }
    if (ownsExecutor) {
      exec.shutdownNow();
    }
    SwingUtilities.invokeLater(channelPicker::hide);
  }

  private void buildHeader() {
    title.setFont(title.getFont().deriveFont(java.awt.Font.BOLD));
    configureTopActionButtons();

    JPanel header =
        new JPanel(
            MigLayouts.fillXWrap(
                "8 10 6 10",
                7,
                "[grow,fill][right][pref!][pref!][pref!][pref!][pref!]",
                MigLayouts.rows(2, 2)));
    header.add(title, MigConstraints.growX());
    header.add(new JLabel(message("logViewer.label.maxRows")), "");
    header.add(limitSpinner, MigConstraints.width(84));
    header.add(searchButton, MigConstraints.sizeGroup(VIEWER_BUTTON_SIZE_GROUP));
    header.add(resetButton, MigConstraints.sizeGroup(VIEWER_BUTTON_SIZE_GROUP));
    header.add(columnsButton, MigConstraints.sizeGroup(VIEWER_BUTTON_SIZE_GROUP));
    header.add(exportButton, MigConstraints.sizeGroup(VIEWER_BUTTON_SIZE_GROUP));
    header.add(subtitle, MigConstraints.spanXGrowX(7));
    north.add(header, BorderLayout.CENTER);
  }

  private void buildFilters() {
    JPanel filters =
        new JPanel(
            MigLayouts.fillXWrapWithHideMode(
                "4 10 8 10", 1, 3, MigLayoutConstraints.GROW_FILL, MigLayouts.rows(3, 2)));

    nickMode.setRenderer(modeRenderer());
    messageMode.setRenderer(modeRenderer());
    hostmaskMode.setRenderer(modeRenderer());
    channelMode.setRenderer(modeRenderer());
    datePreset.setRenderer(datePresetRenderer());
    nickMode.setSelectedItem(ChatLogViewerMatchMode.CONTAINS);
    messageMode.setSelectedItem(ChatLogViewerMatchMode.CONTAINS);
    hostmaskMode.setSelectedItem(ChatLogViewerMatchMode.CONTAINS);
    channelMode.setSelectedItem(ChatLogViewerMatchMode.CONTAINS);

    nickField.setToolTipText(message("logViewer.tooltip.nick"));
    nickField.putClientProperty(
        FlatClientProperties.PLACEHOLDER_TEXT, message("logViewer.placeholder.nick"));
    messageField.setToolTipText(message("logViewer.tooltip.message"));
    messageField.putClientProperty(
        FlatClientProperties.PLACEHOLDER_TEXT, message("logViewer.placeholder.message"));
    hostmaskField.setToolTipText(message("logViewer.tooltip.hostmask"));
    hostmaskField.putClientProperty(
        FlatClientProperties.PLACEHOLDER_TEXT, message("logViewer.placeholder.hostmask"));
    channelField.setToolTipText(message("logViewer.tooltip.channel"));
    channelField.putClientProperty(
        FlatClientProperties.PLACEHOLDER_TEXT, message("logViewer.placeholder.channel"));
    channelListButton.setToolTipText(message("logViewer.tooltip.chooseChannels"));
    configureInlineActionButton(
        channelListButton, "channel", message("logViewer.tooltip.chooseChannels"));
    datePreset.setToolTipText(message("logViewer.tooltip.dateWindow"));
    includeServerEvents.setToolTipText(message("logViewer.tooltip.serverEvents"));
    includeProtocolDetails.setToolTipText(message("logViewer.tooltip.protocolDebug"));

    JPanel quickRow =
        new JPanel(
            MigLayouts.fillXWithHideMode(
                0, 3, "[right][grow,fill][pref!][right][grow,fill][pref!][pref!]", "[]"));
    quickRow.add(new JLabel(message("logViewer.label.nick")), "");
    quickRow.add(nickField, MigConstraints.pushXGrowX());
    quickRow.add(nickMode, MigConstraints.width(88));
    quickRow.add(new JLabel(message("logViewer.label.channel")), "");
    quickRow.add(channelField, MigConstraints.pushXGrowX());
    quickRow.add(channelMode, MigConstraints.width(88));
    quickRow.add(channelListButton, MigConstraints.width(34));
    filters.add(quickRow, MigConstraints.growX());

    JPanel messageRow =
        new JPanel(
            MigLayouts.fillXWithHideMode(0, 3, "[right][grow,fill][pref!][grow,fill]", "[]"));
    messageRow.add(new JLabel(message("logViewer.label.message")), "");
    messageRow.add(messageField, MigConstraints.pushXGrowX());
    messageRow.add(messageMode, MigConstraints.width(88));
    messageRow.add(new JLabel(""), MigConstraints.pushXGrowX());
    filters.add(messageRow, MigConstraints.growX());

    JPanel dateRow =
        new JPanel(
            MigLayouts.fillXWithHideMode(
                0, 3, "[right][pref!][right][pref!][right][pref!][grow,fill]", "[]"));
    dateRow.add(new JLabel(message("logViewer.label.range")), "");
    dateRow.add(datePreset, MigConstraints.width(100));
    dateRow.add(fromLabel, "");
    dateRow.add(fromSpinner, MigConstraints.width(145));
    dateRow.add(toLabel, "");
    dateRow.add(toSpinner, MigConstraints.width(145));
    dateRow.add(new JLabel(""), MigConstraints.pushXGrowX());
    filters.add(dateRow, MigConstraints.growX());

    advancedPanel.add(new JLabel(message("logViewer.label.hostmask")), "");
    advancedPanel.add(hostmaskField, MigConstraints.pushXGrowX());
    advancedPanel.add(hostmaskMode, MigConstraints.width(88));
    advancedPanel.add(new JLabel(""), MigConstraints.pushXGrowX());
    filters.add(advancedPanel, MigConstraints.growX());

    JPanel visibilityRow =
        new JPanel(MigLayouts.fillXWithHideMode(0, 3, "[right][pref!][pref!][grow,fill]", "[]"));
    visibilityRow.add(new JLabel(message("logViewer.label.show")), "");
    visibilityRow.add(includeServerEvents, "");
    visibilityRow.add(includeProtocolDetails, "");
    visibilityRow.add(new JLabel(""), MigConstraints.pushXGrowX());
    filters.add(visibilityRow, MigConstraints.growX());

    footer.add(filters, BorderLayout.NORTH);
    updateChannelFilterUi();
    updateDatePresetUi();
  }

  private void buildStatusBar() {
    JPanel south = new JPanel(new BorderLayout());
    south.setBorder(BorderFactory.createEmptyBorder(6, 10, 8, 10));
    south.add(status, BorderLayout.CENTER);
    footer.add(south, BorderLayout.SOUTH);
  }

  private void installListeners() {
    datePreset.addActionListener(e -> updateDatePresetUi());
    searchButton.addActionListener(e -> runSearch(false));
    resetButton.addActionListener(e -> resetFiltersAndSearch());
    exportButton.addActionListener(e -> exportVisibleRows());
    columnsButton.addActionListener(e -> results.showColumnsMenu(columnsButton));
    channelListButton.addActionListener(e -> showChannelListPickerDialog());
    includeServerEvents.addActionListener(e -> runSearch(false));
    includeProtocolDetails.addActionListener(e -> runSearch(false));

    nickField.addActionListener(e -> runSearch(false));
    messageField.addActionListener(e -> runSearch(false));
    hostmaskField.addActionListener(e -> runSearch(false));
    channelField.addActionListener(e -> runSearch(false));
    channelMode.addActionListener(e -> updateChannelFilterUi());
  }

  private void refreshAvailability() {
    if (!service.enabled()) {
      title.setText(message("logViewer.title"));
      subtitle.setText(message("logViewer.subtitle.disabled"));
      status.setText(
          message("logViewer.status.enableLogging", ConfigPropertyKeys.LOGGING_ENABLED_TRUE));
      setControlsEnabled(false);
      results.setRows(List.of());
      return;
    }
    setControlsEnabled(true);
    updateButtons(false);
  }

  private void setControlsEnabled(boolean enabled) {
    nickField.setEnabled(enabled);
    nickMode.setEnabled(enabled);
    messageField.setEnabled(enabled);
    messageMode.setEnabled(enabled);
    hostmaskField.setEnabled(enabled);
    hostmaskMode.setEnabled(enabled);
    channelMode.setEnabled(enabled);
    datePreset.setEnabled(enabled);
    limitSpinner.setEnabled(enabled);
    includeServerEvents.setEnabled(enabled);
    includeProtocolDetails.setEnabled(enabled);
    fromSpinner.setEnabled(enabled && selectedDatePreset() == DateRangePreset.CUSTOM);
    toSpinner.setEnabled(enabled && selectedDatePreset() == DateRangePreset.CUSTOM);
    updateChannelFilterUi();
    updateButtons(false);
  }

  private void updateHeader() {
    String sid = serverId;
    if (sid.isEmpty()) {
      title.setText(message("logViewer.title"));
      subtitle.setText(message("logViewer.subtitle.selectServer"));
      status.setText(" ");
      return;
    }
    title.setText(message("logViewer.title.server", sid));
    subtitle.setText(message("logViewer.subtitle.server", sid));
    status.setText(" ");
  }

  private void resetFiltersAndSearch() {
    nickField.setText("");
    messageField.setText("");
    hostmaskField.setText("");
    channelField.setText("");
    nickMode.setSelectedItem(ChatLogViewerMatchMode.CONTAINS);
    messageMode.setSelectedItem(ChatLogViewerMatchMode.CONTAINS);
    hostmaskMode.setSelectedItem(ChatLogViewerMatchMode.CONTAINS);
    channelMode.setSelectedItem(ChatLogViewerMatchMode.CONTAINS);
    includeServerEvents.setSelected(false);
    includeProtocolDetails.setSelected(false);
    datePreset.setSelectedItem(DateRangePreset.ALL_TIME);
    updateDatePresetUi();
    Date now = new Date();
    fromSpinner.setValue(new Date(Math.max(0L, now.getTime() - Duration.ofDays(1).toMillis())));
    toSpinner.setValue(now);
    limitSpinner.setValue(500);
    runSearch(false);
  }

  private void runSearch(boolean auto) {
    if (!service.enabled()) return;
    String sid = serverId;
    if (sid.isEmpty()) {
      status.setText(message("logViewer.status.selectServer"));
      return;
    }

    ChatLogViewerQuery query = buildQuery(sid);
    long req = requestSeq.incrementAndGet();

    Future<?> prev = runningTask;
    if (prev != null) {
      try {
        prev.cancel(true);
      } catch (Exception ignored) {
      }
    }

    setBusy(
        true,
        auto ? message("logViewer.status.loadingLogs") : message("logViewer.status.searchingLogs"));
    runningTask =
        exec.submit(
            () -> {
              long startedNs = System.nanoTime();
              try {
                ChatLogViewerResult result = service.search(query);
                long elapsedMs = Duration.ofNanos(System.nanoTime() - startedNs).toMillis();
                SwingUtilities.invokeLater(() -> applySearchResult(req, query, result, elapsedMs));
              } catch (IllegalArgumentException ex) {
                SwingUtilities.invokeLater(() -> applySearchError(req, ex.getMessage()));
              } catch (Exception ex) {
                log.warn("[ircafe] log viewer search failed", ex);
                SwingUtilities.invokeLater(
                    () ->
                        applySearchError(
                            req, message("logViewer.status.searchFailed.detail", ex.getMessage())));
              }
            });
  }

  private ChatLogViewerQuery buildQuery(String sid) {
    Long fromMs = null;
    Long toMs = null;
    DateRangePreset preset = selectedDatePreset();
    long now = System.currentTimeMillis();
    if (preset == DateRangePreset.CUSTOM) {
      Date from = (Date) fromSpinner.getValue();
      Date to = (Date) toSpinner.getValue();
      if (from != null) fromMs = from.getTime();
      if (to != null) toMs = to.getTime();
    } else if (preset == DateRangePreset.LAST_1_HOUR) {
      fromMs = Math.max(0L, now - Duration.ofHours(1).toMillis());
      toMs = now;
    } else if (preset == DateRangePreset.LAST_24_HOURS) {
      fromMs = Math.max(0L, now - Duration.ofHours(24).toMillis());
      toMs = now;
    } else if (preset == DateRangePreset.LAST_7_DAYS) {
      fromMs = Math.max(0L, now - Duration.ofDays(7).toMillis());
      toMs = now;
    }

    int limit = ((Number) limitSpinner.getValue()).intValue();
    return new ChatLogViewerQuery(
        sid,
        nickField.getText(),
        selectedMode(nickMode),
        messageField.getText(),
        selectedMode(messageMode),
        hostmaskField.getText(),
        selectedMode(hostmaskMode),
        channelField.getText(),
        selectedMode(channelMode),
        includeServerEvents.isSelected(),
        includeProtocolDetails.isSelected(),
        fromMs,
        toMs,
        limit);
  }

  private void applySearchResult(
      long req, ChatLogViewerQuery query, ChatLogViewerResult result, long elapsedMs) {
    if (req != requestSeq.get()) return;

    results.setRows(result.rows());
    updateButtons(false);

    int shown = result.rows().size();
    int limit = query.limit();
    String scannedSegment =
        result.scannedRows() > 0
            ? message("logViewer.status.searchResult.scanned", result.scannedRows())
            : "";
    String limitSegment = "";
    if (result.truncated()) {
      limitSegment =
          result.scanCapped()
              ? message("logViewer.status.searchResult.limitedByScanCap")
              : message("logViewer.status.searchResult.limited");
    }
    status.setText(
        message("logViewer.status.searchResult", shown, scannedSegment, limitSegment, elapsedMs));

    subtitle.setText(message("logViewer.subtitle.rows", shown, limit));
    setBusy(false, "");
  }

  private void applySearchError(long req, String message) {
    if (req != requestSeq.get()) return;
    setBusy(false, "");
    status.setText(Objects.toString(message, message("logViewer.status.searchFailed")));
  }

  private void setBusy(boolean busy, String statusText) {
    Cursor c = busy ? Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR) : Cursor.getDefaultCursor();
    setCursor(c);
    results.component().setCursor(c);
    searchButton.setEnabled(!busy && service.enabled() && !serverId.isEmpty());
    resetButton.setEnabled(!busy && service.enabled());
    columnsButton.setEnabled(!busy && service.enabled());
    exportButton.setEnabled(!busy && service.enabled() && !results.isEmpty());
    if (statusText != null && !statusText.isBlank()) {
      status.setText(statusText);
    }
  }

  private void updateButtons(boolean busy) {
    searchButton.setEnabled(!busy && service.enabled() && !serverId.isEmpty());
    resetButton.setEnabled(!busy && service.enabled());
    columnsButton.setEnabled(!busy && service.enabled());
    exportButton.setEnabled(!busy && service.enabled() && !results.isEmpty());
  }

  private void configureTopActionButtons() {
    limitSpinner.setToolTipText(message("logViewer.tooltip.maxRows"));
    configureTopButton(searchButton, "hourglass", message("logViewer.tooltip.search"));
    configureTopButton(resetButton, "reset", message("logViewer.tooltip.reset"));
    configureTopButton(columnsButton, "settings", message("logViewer.tooltip.columns"));
    configureTopButton(exportButton, "copy", message("logViewer.tooltip.export"));
  }

  private static void configureTopButton(JButton button, String iconName, String tooltip) {
    if (button == null) return;
    button.setText("");
    button.setIcon(SvgIcons.action(iconName, 16));
    button.setDisabledIcon(SvgIcons.actionDisabled(iconName, 16));
    button.setMargin(new Insets(2, 6, 2, 6));
    button.setToolTipText(tooltip);
    button.setFocusable(false);
  }

  private static void configureInlineActionButton(JButton button, String iconName, String tooltip) {
    if (button == null) return;
    button.setText("");
    button.setIcon(SvgIcons.action(iconName, 14));
    button.setDisabledIcon(SvgIcons.actionDisabled(iconName, 14));
    button.setMargin(new Insets(1, 4, 1, 4));
    button.setToolTipText(tooltip);
    button.setFocusable(false);
  }

  private void exportVisibleRows() {
    if (results.isEmpty()) {
      status.setText(message("logViewer.export.noRows"));
      return;
    }

    JFileChooser chooser = new JFileChooser();
    chooser.setDialogTitle(message("logViewer.export.title"));
    chooser.setSelectedFile(new java.io.File(defaultExportFileName()));
    int result = chooser.showSaveDialog(this);
    if (result != JFileChooser.APPROVE_OPTION) return;

    Path path = CsvFile.withExtension(chooser.getSelectedFile().toPath());
    JTable table = results.component();
    int rowCount = table.getRowCount();
    if (rowCount == 0) {
      status.setText(message("logViewer.export.noVisibleRows"));
      return;
    }
    List<List<String>> rows = CsvFile.rows(table, IntStream.range(0, rowCount).toArray());

    setBusy(true, message("logViewer.export.inProgress", rowCount));
    runningTask =
        exec.submit(
            () -> {
              try {
                CsvFile.write(path, rows);
                SwingUtilities.invokeLater(
                    () -> {
                      setBusy(false, "");
                      status.setText(
                          message("logViewer.export.complete", rowCount, path.toAbsolutePath()));
                    });
              } catch (Exception ex) {
                log.warn("[ircafe] log viewer export failed", ex);
                SwingUtilities.invokeLater(
                    () -> {
                      setBusy(false, "");
                      status.setText(message("logViewer.export.failed.status", ex.getMessage()));
                      JOptionPane.showMessageDialog(
                          LogViewerPanel.this,
                          message("logViewer.export.failed.message", ex.getMessage()),
                          message("logViewer.export.failed.title"),
                          JOptionPane.ERROR_MESSAGE);
                    });
              }
            });
  }

  private String defaultExportFileName() {
    String sid = serverId.isBlank() ? "server" : serverId.replaceAll("[^A-Za-z0-9._-]+", "_");
    String ts = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
    return "ircafe-logs-" + sid + "-" + ts + ".csv";
  }

  private void updateChannelFilterUi() {
    boolean enabled = service.enabled() && channelMode.isEnabled();
    ChatLogViewerMatchMode mode = selectedMode(channelMode);
    boolean any = mode == ChatLogViewerMatchMode.ANY;
    boolean list = mode == ChatLogViewerMatchMode.LIST;

    channelField.setEnabled(enabled && !any);
    channelListButton.setEnabled(enabled && !serverId.isBlank());

    if (list) {
      channelField.putClientProperty(
          FlatClientProperties.PLACEHOLDER_TEXT, message("logViewer.placeholder.channelList"));
      channelField.setToolTipText(message("logViewer.tooltip.channelList"));
      channelListButton.setToolTipText(message("logViewer.tooltip.chooseChannelsFromOpenAndLogs"));
    } else if (any) {
      channelField.putClientProperty(
          FlatClientProperties.PLACEHOLDER_TEXT, message("logViewer.placeholder.channelAny"));
      channelField.setToolTipText(message("logViewer.tooltip.channelAny"));
      channelListButton.setToolTipText(message("logViewer.tooltip.chooseChannelsSwitchList"));
    } else {
      channelField.putClientProperty(
          FlatClientProperties.PLACEHOLDER_TEXT, message("logViewer.placeholder.channel"));
      channelField.setToolTipText(message("logViewer.tooltip.channel"));
      channelListButton.setToolTipText(message("logViewer.tooltip.chooseChannels"));
    }
  }

  private void showChannelListPickerDialog() {
    if (!service.enabled()) return;
    String sid = Objects.toString(serverId, "").trim();
    if (sid.isEmpty()) {
      status.setText(message("logViewer.status.selectServer"));
      return;
    }

    List<String> openChannels = openChannels(sid);
    status.setText(message("logViewer.channelPicker.status.loading"));
    exec.submit(
        () -> {
          List<LogChannelOption> options =
              LogChannelOption.merge(openChannels, loggedChannels(sid));
          SwingUtilities.invokeLater(() -> presentChannelListPicker(sid, options, openChannels));
        });
  }

  private List<String> openChannels(String serverId) {
    try {
      List<String> open = openChannelsProvider.apply(serverId);
      if (open == null) return List.of();
      return open.stream()
          .map(name -> Objects.toString(name, "").trim())
          .filter(LogChannelOption::isChannelName)
          .toList();
    } catch (Exception ignored) {
      return List.of();
    }
  }

  private List<String> loggedChannels(String serverId) {
    try {
      List<String> logged = service.listUniqueChannels(serverId, CHANNEL_PICKER_LIMIT);
      return logged == null ? List.of() : logged;
    } catch (Exception ex) {
      log.debug("[ircafe] log viewer channel options lookup failed for server={}", serverId, ex);
      return List.of();
    }
  }

  private void presentChannelListPicker(
      String serverId, List<LogChannelOption> options, List<String> openChannels) {
    if (!Objects.equals(this.serverId, serverId)) return;
    if (options.isEmpty()) {
      status.setText(message("logViewer.channelPicker.status.noneAvailable"));
      JOptionPane.showMessageDialog(
          this,
          message("logViewer.channelPicker.noneAvailable.message"),
          message("logViewer.channelPicker.title"),
          JOptionPane.INFORMATION_MESSAGE);
      return;
    }

    Set<String> selected = LogChannelOption.parseList(channelField.getText());
    selected.addAll(openChannels);
    channelPicker.show(options, selected);
    status.setText(message("logViewer.channelPicker.status.loaded", options.size()));
  }

  private void applyPickedChannels(List<String> channels) {
    channelMode.setSelectedItem(
        channels.isEmpty() ? ChatLogViewerMatchMode.ANY : ChatLogViewerMatchMode.LIST);
    channelField.setText(String.join(", ", channels));
    updateChannelFilterUi();
  }

  private static DefaultListCellRenderer modeRenderer() {
    return new DefaultListCellRenderer() {
      @Override
      public Component getListCellRendererComponent(
          javax.swing.JList<?> list,
          Object value,
          int index,
          boolean isSelected,
          boolean cellHasFocus) {
        super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
        if (value instanceof ChatLogViewerMatchMode mode) {
          setText(modeLabel(mode));
        }
        return this;
      }
    };
  }

  private static String modeLabel(ChatLogViewerMatchMode mode) {
    if (mode == null) return message("logViewer.matchMode.contains");
    return switch (mode) {
      case ANY -> message("logViewer.matchMode.any");
      case CONTAINS -> message("logViewer.matchMode.contains");
      case GLOB -> message("logViewer.matchMode.glob");
      case REGEX -> message("logViewer.matchMode.regex");
      case LIST -> message("logViewer.matchMode.list");
    };
  }

  private static ChatLogViewerMatchMode selectedMode(JComboBox<ChatLogViewerMatchMode> combo) {
    Object o = combo.getSelectedItem();
    if (o instanceof ChatLogViewerMatchMode mode) return mode;
    return ChatLogViewerMatchMode.CONTAINS;
  }

  private static DefaultListCellRenderer datePresetRenderer() {
    return new DefaultListCellRenderer() {
      @Override
      public Component getListCellRendererComponent(
          javax.swing.JList<?> list,
          Object value,
          int index,
          boolean isSelected,
          boolean cellHasFocus) {
        super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
        if (value instanceof DateRangePreset preset) {
          setText(preset.label());
        }
        return this;
      }
    };
  }

  private DateRangePreset selectedDatePreset() {
    Object o = datePreset.getSelectedItem();
    if (o instanceof DateRangePreset preset) return preset;
    return DateRangePreset.ALL_TIME;
  }

  private void updateDatePresetUi() {
    boolean custom = selectedDatePreset() == DateRangePreset.CUSTOM;
    fromLabel.setVisible(custom);
    fromSpinner.setVisible(custom);
    toLabel.setVisible(custom);
    toSpinner.setVisible(custom);
    boolean enabled = service.enabled();
    fromSpinner.setEnabled(enabled && custom);
    toSpinner.setEnabled(enabled && custom);
    revalidate();
    repaint();
  }

  private enum DateRangePreset {
    ALL_TIME("logViewer.datePreset.allTime"),
    LAST_1_HOUR("logViewer.datePreset.last1h"),
    LAST_24_HOURS("logViewer.datePreset.last24h"),
    LAST_7_DAYS("logViewer.datePreset.last7d"),
    CUSTOM("logViewer.datePreset.custom");

    private final String code;

    DateRangePreset(String code) {
      this.code = code;
    }

    private String label() {
      return message(code);
    }
  }
}

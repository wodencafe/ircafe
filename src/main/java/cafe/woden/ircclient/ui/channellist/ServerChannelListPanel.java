package cafe.woden.ircclient.ui.channellist;

import static cafe.woden.ircclient.ui.channellist.ChannelListKeys.normalizeChannel;
import static cafe.woden.ircclient.ui.channellist.ChannelListKeys.normalizeServerId;
import static cafe.woden.ircclient.ui.channellist.ChannelListWidgets.ACTION_ICON_SIZE;
import static cafe.woden.ircclient.ui.channellist.ChannelListWidgets.configureActionButton;

import cafe.woden.ircclient.ui.channellist.ChannelListPanel.ListEntryRow;
import cafe.woden.ircclient.ui.channellist.ChannelListPanel.ManagedChannelRow;
import cafe.woden.ircclient.ui.icons.SvgIcons;
import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.util.MigConstraints;
import cafe.woden.ircclient.ui.util.MigLayouts;
import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.TableRowSorter;

/** The channels a server lists on request, with controls to search, filter and join them. */
final class ServerChannelListPanel extends JPanel {

  private final UiMessages messages;
  private final Supplier<ChannelListActions> actions;
  private final Predicate<String> isMatrixServer;
  private final BiFunction<String, String, ManagedChannelRow> managedChannel;
  private final BiConsumer<String, ListEntryRow> showDetails;
  private final Runnable onListChanged;

  private final ChannelListUxMode ircUxMode = new IrcChannelListUxMode();
  private final ChannelListUxMode matrixUxMode = new MatrixChannelListUxMode();
  private final ChannelListUxMode.Context uxContext = new UxContext();
  private final ServerChannelTableModel model;
  private final JTable table;
  private final JTextArea subtitle = createSubtitleArea(ircUxMode.defaultHint());
  private final JTextField filterField = new JTextField();
  private final TableRowSorter<ServerChannelTableModel> sorter;
  private final JButton runListButton = new JButton();
  private final JButton searchButton = new JButton();
  private final SearchButtonActivity searchActivity;
  private final JButton nextPageButton = new JButton();
  private final JButton detailsButton = new JButton();
  private final JButton clearButton = new JButton();
  private final JPopupMenu contextMenu = new JPopupMenu();
  private final JMenuItem joinMenuItem = new JMenuItem();
  private final JMenuItem detailsMenuItem = new JMenuItem();

  private final Map<String, ArrayList<ListEntryRow>> rowsByServer = new HashMap<>();
  private final Map<String, String> statusByServer = new HashMap<>();
  private final Map<String, Boolean> loadingByServer = new HashMap<>();
  private final Map<String, ChannelListRequestType> requestTypeByServer = new HashMap<>();
  private volatile String serverId = "";

  /**
   * @param managedChannel finds a server's managed channel, or null if it has none by that name
   * @param showDetails shows the details of a server's listed channel
   * @param onListChanged runs after any server's list or status changes
   */
  ServerChannelListPanel(
      UiMessages messages,
      Supplier<ChannelListActions> actions,
      Predicate<String> isMatrixServer,
      BiFunction<String, String, ManagedChannelRow> managedChannel,
      BiConsumer<String, ListEntryRow> showDetails,
      Runnable onListChanged) {
    super(new BorderLayout(0, 8));
    this.messages = Objects.requireNonNull(messages, "messages");
    this.actions = Objects.requireNonNull(actions, "actions");
    this.isMatrixServer = Objects.requireNonNull(isMatrixServer, "isMatrixServer");
    this.managedChannel = Objects.requireNonNull(managedChannel, "managedChannel");
    this.showDetails = Objects.requireNonNull(showDetails, "showDetails");
    this.onListChanged = Objects.requireNonNull(onListChanged, "onListChanged");
    model =
        new ServerChannelTableModel(
            message("channelList.column.channel"),
            message("channelList.column.users"),
            message("channelList.column.topic"));
    table = new JTable(model);
    sorter = new TableRowSorter<>(model);
    setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

    JPanel controls = new JPanel(MigLayouts.fillX("[][][][][]push[][grow,fill]", "[]"));
    configureActionButton(
        runListButton,
        "refresh",
        message("channelList.action.runList.tooltip"),
        message("channelList.action.runList.accessible"));
    runListButton.setToolTipText(message("channelList.action.runList.tooltip"));
    runListButton.addActionListener(e -> runListRequested());

    configureActionButton(
        searchButton,
        "help",
        message("channelList.action.runAlis.tooltip"),
        message("channelList.action.runAlis.accessible"));
    searchActivity = new SearchButtonActivity(searchButton);
    searchButton.addActionListener(e -> runSearchRequested());

    configureActionButton(
        nextPageButton,
        "play",
        message("channelList.action.runMatrixNext.tooltip"),
        message("channelList.action.runMatrixNext.accessible"));
    nextPageButton.addActionListener(e -> runNextPageRequested());
    nextPageButton.setVisible(false);

    configureActionButton(
        detailsButton,
        "eye",
        message("channelList.action.channelDetails.tooltip"),
        message("channelList.action.channelDetails.accessible"));
    detailsButton.addActionListener(e -> showDetailsForSelection());

    configureActionButton(
        clearButton,
        "trash",
        message("channelList.action.clearList.tooltip"),
        message("channelList.action.clearList.accessible"));
    clearButton.addActionListener(e -> clearCurrentServer());

    controls.add(runListButton);
    controls.add(searchButton);
    controls.add(nextPageButton);
    controls.add(detailsButton);
    controls.add(clearButton);
    controls.add(new JLabel(message("channelList.filter.label")), MigConstraints.gapLeft(12));
    controls.add(filterField, MigConstraints.pushXGrowX());

    subtitle.setBorder(BorderFactory.createEmptyBorder(0, 2, 0, 0));
    JPanel north = new JPanel(new BorderLayout(0, 6));
    north.add(controls, BorderLayout.NORTH);
    north.add(subtitle, BorderLayout.SOUTH);
    add(north, BorderLayout.NORTH);

    table.setFillsViewportHeight(true);
    table.setRowSelectionAllowed(true);
    table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    table.setShowHorizontalLines(false);
    table.setShowVerticalLines(false);
    table.setRowSorter(sorter);
    sorter.setSortsOnUpdates(false);
    table.getTableHeader().setReorderingAllowed(false);
    table.getColumnModel().getColumn(ServerChannelTableModel.COL_CHANNEL).setPreferredWidth(220);
    table.getColumnModel().getColumn(ServerChannelTableModel.COL_USERS).setPreferredWidth(90);
    table.getColumnModel().getColumn(ServerChannelTableModel.COL_TOPIC).setPreferredWidth(880);
    table.setToolTipText(message("channelList.list.tooltip"));

    table
        .getSelectionModel()
        .addListSelectionListener(
            e -> {
              if (!e.getValueIsAdjusting()) updateButtons();
            });

    filterField.setToolTipText(message("channelList.filter.tooltip"));
    filterField
        .getDocument()
        .addDocumentListener(
            new DocumentListener() {
              @Override
              public void insertUpdate(DocumentEvent e) {
                applyFilter();
              }

              @Override
              public void removeUpdate(DocumentEvent e) {
                applyFilter();
              }

              @Override
              public void changedUpdate(DocumentEvent e) {
                applyFilter();
              }
            });

    table.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mousePressed(MouseEvent e) {
            maybeShowContextMenu(e);
          }

          @Override
          public void mouseReleased(MouseEvent e) {
            maybeShowContextMenu(e);
          }

          @Override
          public void mouseClicked(MouseEvent e) {
            if (!SwingUtilities.isLeftMouseButton(e)) return;
            int viewRow = table.rowAtPoint(e.getPoint());
            if (viewRow < 0) return;
            if (e.getClickCount() < 2) return;
            joinChannelAtViewRow(viewRow);
          }
        });

    table.addMouseMotionListener(
        new MouseAdapter() {
          @Override
          public void mouseMoved(MouseEvent e) {
            if (isLoading()) {
              table.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
              return;
            }
            int viewRow = table.rowAtPoint(e.getPoint());
            table.setCursor(
                viewRow >= 0
                    ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                    : Cursor.getDefaultCursor());
          }
        });

    JScrollPane scroll = new JScrollPane(table);
    scroll.setBorder(null);
    add(scroll, BorderLayout.CENTER);
    configureContextMenu();
    updateActionPresentation();
    updateButtons();
    updateHeader();
  }

  /** Switches to another server's list; a blank id shows none. */
  void showServer(String serverId) {
    this.serverId = normalizeServerId(serverId);
    updateActionPresentation();
    refreshRows();
  }

  /** Starts a new list, replacing what the server listed before. */
  void beginList(String serverId, String banner) {
    String sid = normalizeServerId(serverId);
    if (sid.isEmpty()) return;

    uxModeForServer(sid).onBeginList(sid, banner);

    rowsByServer.put(sid, new ArrayList<>());
    statusByServer.put(sid, normalizeBanner(banner));
    loadingByServer.put(sid, Boolean.TRUE);
    if (requestTypeByServer.getOrDefault(sid, ChannelListRequestType.UNKNOWN)
        == ChannelListRequestType.UNKNOWN) {
      requestTypeByServer.put(sid, uxModeForServer(sid).inferRequestTypeFromBanner(banner));
    }
    if (sid.equals(this.serverId)) {
      refreshRows();
    }
    onListChanged.run();
  }

  void appendEntries(String serverId, List<ListEntryRow> entries) {
    String sid = normalizeServerId(serverId);
    if (sid.isEmpty() || entries == null || entries.isEmpty()) return;

    ArrayList<ListEntryRow> toAppend = new ArrayList<>(entries.size());
    for (ListEntryRow entry : entries) {
      if (entry == null) continue;
      String ch = Objects.toString(entry.channel(), "").trim();
      if (ch.isEmpty()) continue;
      toAppend.add(
          new ListEntryRow(
              ch, Math.max(0, entry.visibleUsers()), Objects.toString(entry.topic(), "").trim()));
    }
    if (toAppend.isEmpty()) return;

    ArrayList<ListEntryRow> rows = rowsByServer.computeIfAbsent(sid, __ -> new ArrayList<>());
    rows.addAll(toAppend);

    if (sid.equals(this.serverId)) {
      model.addRows(toAppend);
      updateHeader();
      updateButtons();
    }
    onListChanged.run();
  }

  /** Marks the list as complete and shows why it ended. */
  void endList(String serverId, String summary) {
    String sid = normalizeServerId(serverId);
    if (sid.isEmpty()) return;

    String base = Objects.toString(summary, "").trim();
    if (base.isEmpty()) base = message("channelList.status.endOfList");
    uxModeForServer(sid).onEndList(sid, base);
    statusByServer.put(sid, base);
    loadingByServer.put(sid, Boolean.FALSE);
    if (sid.equals(this.serverId)) {
      updateHeader();
      updateButtons();
    }
    onListChanged.run();
  }

  /** Returns the listed channel with this name, ignoring case, or null. */
  ListEntryRow find(String sid, String channel) {
    String needle = normalizeChannel(channel);
    if (needle.isEmpty()) return null;
    List<ListEntryRow> rows = rowsByServer.getOrDefault(sid, new ArrayList<>());
    for (ListEntryRow row : rows) {
      if (row == null) continue;
      if (needle.equalsIgnoreCase(normalizeChannel(row.channel()))) return row;
    }
    return null;
  }

  private void refreshRows() {
    String sid = serverId;
    List<ListEntryRow> rows =
        sid.isEmpty() ? List.of() : List.copyOf(rowsByServer.getOrDefault(sid, new ArrayList<>()));
    model.setRows(rows);
    updateHeader();
    updateButtons();
  }

  private void updateHeader() {
    String sid = serverId;
    if (sid.isEmpty()) {
      subtitle.setText(ircUxMode.defaultHint());
      return;
    }

    int totalCount = model.getRowCount();
    int visibleCount = table.getRowCount();
    String filter = Objects.toString(filterField.getText(), "").trim();
    boolean filtered = !filter.isEmpty();
    String status = Objects.toString(statusByServer.get(sid), "").trim();
    if (status.isEmpty()) {
      if (totalCount == 0) {
        subtitle.setText(defaultHintForServer(sid));
      } else if (filtered) {
        subtitle.setText(message("channelList.summary.filtered", sid, visibleCount, totalCount));
      } else {
        subtitle.setText(message("channelList.summary.channels", sid, totalCount));
      }
      return;
    }
    if (totalCount > 0) {
      if (filtered) {
        subtitle.setText(
            message("channelList.summary.status.filtered", sid, status, visibleCount, totalCount));
      } else {
        subtitle.setText(message("channelList.summary.status.channels", sid, status, totalCount));
      }
    } else {
      subtitle.setText(message("channelList.summary.status", sid, status));
    }
  }

  private void applyFilter() {
    String filter = Objects.toString(filterField.getText(), "").trim();
    if (filter.isEmpty()) {
      sorter.setRowFilter(null);
      updateHeader();
      return;
    }

    String[] terms = filter.toLowerCase(Locale.ROOT).split("\\s+");
    sorter.setRowFilter(
        new RowFilter<>() {
          @Override
          public boolean include(
              Entry<? extends ServerChannelTableModel, ? extends Integer> entry) {
            String channel =
                Objects.toString(entry.getStringValue(ServerChannelTableModel.COL_CHANNEL), "")
                    .toLowerCase(Locale.ROOT);
            String users =
                Objects.toString(entry.getStringValue(ServerChannelTableModel.COL_USERS), "")
                    .toLowerCase(Locale.ROOT);
            String topic =
                Objects.toString(entry.getStringValue(ServerChannelTableModel.COL_TOPIC), "")
                    .toLowerCase(Locale.ROOT);
            for (String term : terms) {
              if (term == null || term.isBlank()) continue;
              if (channel.contains(term) || users.contains(term) || topic.contains(term)) continue;
              return false;
            }
            return true;
          }
        });
    updateHeader();
  }

  private void runListRequested() {
    String sid = serverId;
    if (sid.isEmpty()) return;
    uxModeForServer(sid).runPrimaryAction(uxContext, sid);
  }

  private boolean confirmFullListRequest() {
    Window owner = SwingUtilities.getWindowAncestor(this);
    int choice =
        JOptionPane.showConfirmDialog(
            owner,
            message("channelList.confirmFullList.message"),
            message("channelList.confirmFullList.title"),
            JOptionPane.YES_NO_OPTION,
            JOptionPane.WARNING_MESSAGE);
    return choice == JOptionPane.YES_OPTION;
  }

  private void runSearchRequested() {
    String sid = serverId;
    if (sid.isEmpty()) return;
    uxModeForServer(sid).runSecondaryAction(uxContext, sid);
  }

  private void runNextPageRequested() {
    String sid = serverId;
    if (sid.isEmpty()) return;
    uxModeForServer(sid).runPagingAction(uxContext, sid);
  }

  private void clearFilterText() {
    if (!filterField.getText().isBlank()) {
      filterField.setText("");
    }
  }

  private void clearCurrentServer() {
    String sid = normalizeServerId(serverId);
    if (sid.isEmpty()) return;
    rowsByServer.remove(sid);
    statusByServer.remove(sid);
    loadingByServer.remove(sid);
    requestTypeByServer.remove(sid);
    table.clearSelection();
    refreshRows();
    onListChanged.run();
  }

  private void emitRunListRequest() {
    ChannelListActions owner = actions.get();
    if (owner != null) SwingUtilities.invokeLater(owner::runList);
  }

  private void emitRunCommand(String command) {
    String cmd = Objects.toString(command, "").trim();
    if (cmd.isEmpty()) return;
    ChannelListActions owner = actions.get();
    if (owner != null) SwingUtilities.invokeLater(() -> owner.runListCommand(cmd));
  }

  void updateButtons() {
    int row = table.getSelectedRow();
    boolean hasServer = !serverId.isBlank();
    boolean busy = isLoading();
    ChannelListUxMode mode = uxModeForServer(serverId);
    String sid = normalizeServerId(serverId);

    applyActionPresentation(mode.actionPresentation());
    detailsButton.setEnabled(row >= 0 && hasServer);
    clearButton.setEnabled(hasServer && !busy && hasClearableData(sid));
    runListButton.setEnabled(hasServer && !busy);
    searchButton.setEnabled(hasServer && !busy);
    nextPageButton.setEnabled(hasServer && !busy && mode.isPagingActionEnabled(serverId));
    updateBusyIndicator(busy);
  }

  private void updateActionPresentation() {
    applyActionPresentation(uxModeForServer(serverId).actionPresentation());
  }

  private void applyActionPresentation(ChannelListUxMode.ActionPresentation presentation) {
    if (presentation == null) return;
    runListButton.setToolTipText(presentation.primaryTooltip());
    runListButton.getAccessibleContext().setAccessibleName(presentation.primaryAccessibleName());
    searchButton.setToolTipText(presentation.secondaryTooltip());
    searchButton.getAccessibleContext().setAccessibleName(presentation.secondaryAccessibleName());
    nextPageButton.setVisible(presentation.pagingVisible());
    nextPageButton.setToolTipText(presentation.pagingTooltip());
    nextPageButton.getAccessibleContext().setAccessibleName(presentation.pagingAccessibleName());
  }

  private String defaultHintForServer(String sid) {
    String server = normalizeServerId(sid);
    if (server.isEmpty()) return ircUxMode.defaultHint();
    return uxModeForServer(server).defaultHint();
  }

  private ChannelListUxMode uxModeForServer(String sid) {
    return isMatrixServer.test(sid) ? matrixUxMode : ircUxMode;
  }

  private void configureContextMenu() {
    joinMenuItem.addActionListener(e -> joinSelectedChannel());
    detailsMenuItem.setText(message("channelList.menu.channelDetails"));
    detailsMenuItem.setIcon(SvgIcons.action("eye", ACTION_ICON_SIZE));
    detailsMenuItem.addActionListener(e -> showDetailsForSelection());
    contextMenu.add(joinMenuItem);
    contextMenu.add(detailsMenuItem);
  }

  private void maybeShowContextMenu(MouseEvent event) {
    if (event == null || !event.isPopupTrigger()) return;
    int viewRow = table.rowAtPoint(event.getPoint());
    if (viewRow < 0) return;
    table.getSelectionModel().setSelectionInterval(viewRow, viewRow);
    ListEntryRow selected = selectedRow();
    if (selected == null) return;
    prepareContextMenu(selected.channel());
    contextMenu.show(table, event.getX(), event.getY());
  }

  private void joinSelectedChannel() {
    ListEntryRow selected = selectedRow();
    if (selected == null) return;
    joinChannel(selected.channel());
  }

  private void joinChannelAtViewRow(int viewRow) {
    if (viewRow < 0) return;
    int modelRow = table.convertRowIndexToModel(viewRow);
    String channel = model.channelAt(modelRow);
    joinChannel(channel);
  }

  private void joinChannel(String channel) {
    String ch = normalizeChannel(channel);
    if (ch.isEmpty()) return;
    ChannelListActions owner = actions.get();
    if (owner != null) owner.joinChannel(ch);
  }

  private void prepareContextMenu(String channel) {
    String ch = normalizeChannel(channel);
    ManagedChannelRow managed = managedChannel.apply(serverId, ch);
    if (managed != null && !managed.detached()) {
      joinMenuItem.setText(message("channelList.menu.selectChannel"));
      joinMenuItem.setIcon(SvgIcons.action("channel", ACTION_ICON_SIZE));
      joinMenuItem.setToolTipText(message("channelList.menu.selectChannel.tooltip"));
      joinMenuItem
          .getAccessibleContext()
          .setAccessibleName(message("channelList.menu.selectChannel.accessible"));
      return;
    }
    if (managed != null) {
      joinMenuItem.setText(message("channelList.menu.reconnectChannel"));
      joinMenuItem.setIcon(SvgIcons.action("play", ACTION_ICON_SIZE));
      joinMenuItem.setToolTipText(message("channelList.menu.reconnectChannel.tooltip"));
      joinMenuItem
          .getAccessibleContext()
          .setAccessibleName(message("channelList.menu.reconnectChannel.accessible"));
      return;
    }
    joinMenuItem.setText(message("channelList.menu.joinChannel"));
    joinMenuItem.setIcon(SvgIcons.action("play", ACTION_ICON_SIZE));
    joinMenuItem.setToolTipText(message("channelList.menu.joinChannel.tooltip"));
    joinMenuItem
        .getAccessibleContext()
        .setAccessibleName(message("channelList.menu.joinChannel.accessible"));
  }

  private ListEntryRow selectedRow() {
    int viewRow = table.getSelectedRow();
    if (viewRow < 0) return null;
    int modelRow = table.convertRowIndexToModel(viewRow);
    return model.rowAt(modelRow);
  }

  private boolean hasClearableData(String serverId) {
    String sid = normalizeServerId(serverId);
    if (sid.isEmpty()) return false;
    if (!rowsByServer.getOrDefault(sid, new ArrayList<>()).isEmpty()) return true;
    return !Objects.toString(statusByServer.get(sid), "").trim().isEmpty();
  }

  private boolean isLoading() {
    String sid = serverId;
    return !sid.isBlank() && Boolean.TRUE.equals(loadingByServer.get(sid));
  }

  private void updateBusyIndicator(boolean busy) {
    String sid = normalizeServerId(serverId);
    ChannelListRequestType requestType =
        sid.isEmpty()
            ? ChannelListRequestType.UNKNOWN
            : requestTypeByServer.getOrDefault(sid, ChannelListRequestType.UNKNOWN);

    if (!busy) {
      table.setCursor(Cursor.getDefaultCursor());
      if ((requestType == ChannelListRequestType.ALIS
              || requestType == ChannelListRequestType.MATRIX_LIST)
          && searchActivity.isRunning()) {
        searchActivity.finish();
      } else if (!searchActivity.isIdle()) {
        searchActivity.reset();
      }
      if (!sid.isEmpty()) {
        requestTypeByServer.remove(sid);
      }
      return;
    }

    if (requestType == ChannelListRequestType.ALIS
        || requestType == ChannelListRequestType.MATRIX_LIST) {
      searchActivity.start();
    } else if (!searchActivity.isIdle()) {
      searchActivity.reset();
    }
    table.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
  }

  private void rememberRequestType(String sid, ChannelListRequestType type) {
    String serverId = normalizeServerId(sid);
    if (serverId.isEmpty() || type == null) return;
    requestTypeByServer.put(serverId, type);
  }

  private void showDetailsForSelection() {
    ListEntryRow selected = selectedRow();
    if (selected == null || serverId.isBlank()) return;
    showDetails.accept(serverId, selected);
  }

  private String normalizeBanner(String banner) {
    String b = Objects.toString(banner, "").trim();
    return b.isEmpty() ? message("channelList.status.loading") : b;
  }

  private static JTextArea createSubtitleArea(String text) {
    JTextArea area = new JTextArea(Objects.toString(text, ""));
    area.setRows(2);
    area.setEditable(false);
    area.setOpaque(false);
    area.setFocusable(false);
    area.setLineWrap(true);
    area.setWrapStyleWord(true);
    area.setBorder(BorderFactory.createEmptyBorder());
    return area;
  }

  @Override
  public void removeNotify() {
    searchActivity.reset();
    super.removeNotify();
  }

  private String message(String code, Object... args) {
    return messages.text(code, args);
  }

  private final class UxContext implements ChannelListUxMode.Context {
    @Override
    public Window ownerWindow() {
      return SwingUtilities.getWindowAncestor(ServerChannelListPanel.this);
    }

    @Override
    public boolean confirmFullListRequest() {
      return ServerChannelListPanel.this.confirmFullListRequest();
    }

    @Override
    public void clearFilterText() {
      ServerChannelListPanel.this.clearFilterText();
    }

    @Override
    public void rememberRequestType(String serverId, ChannelListRequestType requestType) {
      ServerChannelListPanel.this.rememberRequestType(serverId, requestType);
    }

    @Override
    public void beginList(String serverId, String banner) {
      ServerChannelListPanel.this.beginList(serverId, banner);
    }

    @Override
    public void emitRunListRequest() {
      ServerChannelListPanel.this.emitRunListRequest();
    }

    @Override
    public void emitRunCommand(String command) {
      ServerChannelListPanel.this.emitRunCommand(command);
    }

    @Override
    public void updateListButtons() {
      ServerChannelListPanel.this.updateButtons();
    }
  }
}

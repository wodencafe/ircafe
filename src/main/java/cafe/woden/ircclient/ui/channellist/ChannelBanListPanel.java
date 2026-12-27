package cafe.woden.ircclient.ui.channellist;

import static cafe.woden.ircclient.ui.channellist.ChannelListWidgets.configureActionButton;
import static cafe.woden.ircclient.ui.channellist.ChannelListWidgets.readOnlyArea;
import static cafe.woden.ircclient.ui.channellist.ChannelListWidgets.setAreaText;

import cafe.woden.ircclient.ui.channellist.ChannelListPanel.BanListEntryRow;
import cafe.woden.ircclient.ui.channellist.ChannelListPanel.BanListSnapshot;
import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.util.MigLayouts;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;

/** Shows one channel's ban list and lets users with the right privileges change it. */
final class ChannelBanListPanel extends JPanel {

  private record View(BanListSnapshot snapshot, String statusText, boolean resolved) {}

  private final UiMessages messages;
  private final ChannelRequests requests;
  private final ChannelDetailsPrompts prompts;
  private final String serverId;
  private final String channel;

  private final BanListTableModel model;
  private final JTable table;
  private final JTextArea statusArea;
  private final JButton refreshBanListButton = new JButton();
  private final JButton addBanButton = new JButton();
  private final JButton editBanButton = new JButton();
  private final JButton deleteBanButton = new JButton();

  /** Whether a refresh was requested whose result has not arrived yet. */
  private boolean pendingRefresh;

  ChannelBanListPanel(
      UiMessages messages,
      ChannelRequests requests,
      ChannelDetailsPrompts prompts,
      String serverId,
      String channel) {
    super(new BorderLayout(0, 6));
    this.messages = Objects.requireNonNull(messages, "messages");
    this.requests = Objects.requireNonNull(requests, "requests");
    this.prompts = Objects.requireNonNull(prompts, "prompts");
    this.serverId = serverId;
    this.channel = channel;

    View initial = currentView();
    model =
        new BanListTableModel(
            message("channelList.details.banList.column.mask"),
            message("channelList.details.banList.column.setBy"),
            message("channelList.details.banList.column.setAt"));
    model.setRows(initial.snapshot().entries());
    table = new JTable(model);
    table.setFillsViewportHeight(true);
    table.setRowSelectionAllowed(true);
    table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    table.setAutoCreateRowSorter(true);
    table.setShowHorizontalLines(false);
    table.setShowVerticalLines(false);
    table.getTableHeader().setReorderingAllowed(false);
    table.getColumnModel().getColumn(0).setPreferredWidth(280);
    table.getColumnModel().getColumn(1).setPreferredWidth(140);
    table.getColumnModel().getColumn(2).setPreferredWidth(170);
    statusArea = readOnlyArea(initial.statusText(), 2);

    configureActionButton(
        refreshBanListButton,
        "refresh",
        message("channelList.details.button.refreshBanList.tooltip"),
        message("channelList.details.button.refreshBanList.accessible"));
    refreshBanListButton.addActionListener(e -> requestRefresh());

    configureActionButton(
        addBanButton,
        "plus",
        message("channelList.details.button.addBan.tooltip"),
        message("channelList.details.button.addBan.accessible"));
    addBanButton.addActionListener(e -> promptAndAddBan());

    configureActionButton(
        editBanButton,
        "edit",
        message("channelList.details.button.editBan.tooltip"),
        message("channelList.details.button.editBan.accessible"));
    editBanButton.addActionListener(e -> promptAndEditBan());

    configureActionButton(
        deleteBanButton,
        "trash",
        message("channelList.details.button.deleteBan.tooltip"),
        message("channelList.details.button.deleteBan.accessible"));
    deleteBanButton.addActionListener(e -> confirmAndDeleteBan());

    table
        .getSelectionModel()
        .addListSelectionListener(
            e -> {
              if (!e.getValueIsAdjusting()) updateButtons();
            });

    JScrollPane tableScroll = new JScrollPane(table);
    tableScroll.setMinimumSize(new Dimension(180, 180));
    JPanel buttons = new JPanel(MigLayouts.fillX("[][][][]push", "[]"));
    buttons.add(addBanButton);
    buttons.add(editBanButton);
    buttons.add(deleteBanButton);
    buttons.add(refreshBanListButton);
    JPanel statusPanel = new JPanel(new BorderLayout(0, 4));
    statusPanel.add(new JLabel(message("channelList.details.field.status")), BorderLayout.NORTH);
    statusPanel.add(new JScrollPane(statusArea), BorderLayout.CENTER);

    setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
    add(buttons, BorderLayout.NORTH);
    add(tableScroll, BorderLayout.CENTER);
    add(statusPanel, BorderLayout.SOUTH);
    updateButtons();
  }

  /** Shows the latest ban list, keeping the current rows while a requested refresh is pending. */
  void refresh() {
    View view = currentView();
    if (view.resolved()) pendingRefresh = false;
    if (!pendingRefresh) model.setRows(view.snapshot().entries());
    setAreaText(
        statusArea,
        pendingRefresh
            ? message("channelList.details.status.requestedBanListRefresh")
            : view.statusText());
    updateButtons();
  }

  private View currentView() {
    if (!requests.isAvailable()) {
      return new View(
          BanListSnapshot.empty(),
          message("channelList.banList.status.integrationUnavailable"),
          false);
    }
    BanListSnapshot snapshot = requests.banList(serverId, channel);
    if (snapshot == null) {
      return new View(
          BanListSnapshot.empty(), message("channelList.banList.status.unavailable"), false);
    }
    return new View(snapshot, statusText(snapshot), snapshot.hasEntries() || snapshot.hasSummary());
  }

  private String statusText(BanListSnapshot snapshot) {
    if (snapshot.hasSummary()) return snapshot.summary();
    if (snapshot.hasEntries()) {
      int count = snapshot.entries().size();
      return count == 1
          ? message("channelList.banList.status.loadedOne")
          : message("channelList.banList.status.loadedMany", count);
    }
    return message("channelList.banList.status.empty");
  }

  private void updateButtons() {
    boolean canManageBans = requests.canEditModes(serverId, channel);
    BanListEntryRow selected = selectedEntry();
    boolean hasSelection = selected != null;
    String denied = message("channelList.details.editRequiresPrivileges");

    addBanButton.setEnabled(canManageBans);
    addBanButton.setToolTipText(
        canManageBans ? message("channelList.details.button.addBan.tooltip") : denied);
    editBanButton.setEnabled(canManageBans && hasSelection);
    editBanButton.setToolTipText(
        !canManageBans
            ? denied
            : (hasSelection
                ? message("channelList.details.button.editBan.tooltip")
                : message("channelList.details.button.editBan.tooltip.selectEntry")));
    deleteBanButton.setEnabled(canManageBans && hasSelection);
    deleteBanButton.setToolTipText(
        !canManageBans
            ? denied
            : (hasSelection
                ? message("channelList.details.button.deleteBan.tooltip")
                : message("channelList.details.button.deleteBan.tooltip.selectEntry")));
  }

  private BanListEntryRow selectedEntry() {
    int viewRow = table.getSelectedRow();
    return viewRow < 0 ? null : model.rowAt(table.convertRowIndexToModel(viewRow));
  }

  private void requestRefresh() {
    pendingRefresh = true;
    if (requests.refreshBanList(serverId, channel)) {
      setAreaText(statusArea, message("channelList.details.status.requestedBanListRefresh"));
      return;
    }
    pendingRefresh = false;
    setAreaText(statusArea, message("channelList.details.status.banListRefreshUnavailable"));
  }

  private void promptAndAddBan() {
    if (!requests.canEditModes(serverId, channel)) return;
    String mask = prompts.ask(message("channelList.details.prompt.addBan", channel), "");
    if (mask.isEmpty()) return;
    requests.setModes(serverId, channel, "+b " + mask);
    requestRefresh();
  }

  private void promptAndEditBan() {
    if (!requests.canEditModes(serverId, channel)) return;
    BanListEntryRow selected = selectedEntry();
    if (selected == null) return;
    String nextMask =
        prompts.ask(message("channelList.details.prompt.editBan", channel), selected.mask());
    if (nextMask.isEmpty() || nextMask.equals(selected.mask())) return;
    requests.setModes(serverId, channel, "-b " + selected.mask());
    requests.setModes(serverId, channel, "+b " + nextMask);
    requestRefresh();
  }

  private void confirmAndDeleteBan() {
    if (!requests.canEditModes(serverId, channel)) return;
    BanListEntryRow selected = selectedEntry();
    if (selected == null) return;
    boolean confirmed =
        prompts.confirm(
            message("channelList.details.confirm.deleteBan.message", selected.mask(), channel),
            message("channelList.details.confirm.deleteBan.title"));
    if (!confirmed) return;
    requests.setModes(serverId, channel, "-b " + selected.mask());
    requestRefresh();
  }

  private String message(String code, Object... args) {
    return messages.text(code, args);
  }

  private static final class BanListTableModel extends AbstractTableModel {
    private final String[] columns;
    private final ArrayList<BanListEntryRow> rows = new ArrayList<>();

    BanListTableModel(String maskColumn, String setByColumn, String setAtColumn) {
      this.columns = new String[] {maskColumn, setByColumn, setAtColumn};
    }

    void setRows(List<BanListEntryRow> rows) {
      this.rows.clear();
      if (rows != null && !rows.isEmpty()) this.rows.addAll(rows);
      fireTableDataChanged();
    }

    @Override
    public int getRowCount() {
      return rows.size();
    }

    @Override
    public int getColumnCount() {
      return columns.length;
    }

    @Override
    public String getColumnName(int column) {
      return (column >= 0 && column < columns.length) ? columns[column] : "";
    }

    BanListEntryRow rowAt(int rowIndex) {
      if (rowIndex < 0 || rowIndex >= rows.size()) return null;
      return rows.get(rowIndex);
    }

    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
      if (rowIndex < 0 || rowIndex >= rows.size()) return "";
      BanListEntryRow row = rows.get(rowIndex);
      if (row == null) return "";
      return switch (columnIndex) {
        case 0 -> row.mask();
        case 1 -> row.setBy();
        case 2 -> row.setAt();
        default -> "";
      };
    }
  }
}

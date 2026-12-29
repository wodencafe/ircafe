package cafe.woden.ircclient.ui.channellist;

import static cafe.woden.ircclient.ui.channellist.ChannelListKeys.normalizeChannel;
import static cafe.woden.ircclient.ui.channellist.ChannelListKeys.normalizeServerId;
import static cafe.woden.ircclient.ui.channellist.ChannelListWidgets.ACTION_ICON_SIZE;
import static cafe.woden.ircclient.ui.channellist.ChannelListWidgets.configureActionButton;

import cafe.woden.ircclient.ui.channellist.ChannelListPanel.ManagedChannelRow;
import cafe.woden.ircclient.ui.channellist.ChannelListPanel.ManagedSortMode;
import cafe.woden.ircclient.ui.icons.SvgIcons;
import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.util.MigConstraints;
import cafe.woden.ircclient.ui.util.MigLayouts;
import java.awt.BorderLayout;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;

/** The channels a server's profile keeps, with controls to reorder and change them. */
final class ManagedChannelsPanel extends JPanel {

  private final UiMessages messages;
  private final Supplier<ChannelListActions> actions;
  private final BiConsumer<String, ManagedChannelRow> showDetails;

  private final ManagedChannelTableModel model;
  private final JTable table;
  private final JButton addChannelButton = new JButton();
  private final JButton attachDetachButton = new JButton();
  private final JButton closeChannelButton = new JButton();
  private final JButton detailsButton = new JButton();
  private final JButton moveUpButton = new JButton();
  private final JButton moveDownButton = new JButton();
  private final JComboBox<ManagedSortMode> sortModeCombo =
      new JComboBox<>(ManagedSortMode.values());
  private final JLabel subtitle = new JLabel();

  private final Map<String, ArrayList<ManagedChannelRow>> rowsByServer = new HashMap<>();
  private final Map<String, ManagedSortMode> sortModeByServer = new HashMap<>();

  private volatile String serverId = "";
  private boolean syncingSortModeCombo;

  ManagedChannelsPanel(
      UiMessages messages,
      ChannelModeSnapshots modeSnapshots,
      Supplier<ChannelListActions> actions,
      BiConsumer<String, ManagedChannelRow> showDetails) {
    super(new BorderLayout(0, 8));
    this.messages = Objects.requireNonNull(messages, "messages");
    this.actions = Objects.requireNonNull(actions, "actions");
    this.showDetails = Objects.requireNonNull(showDetails, "showDetails");
    model =
        new ManagedChannelTableModel(
            messages, channel -> modeSnapshots.rawModes(serverId, channel));
    table = new JTable(model);
    setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

    subtitle.setBorder(BorderFactory.createEmptyBorder(0, 2, 0, 0));

    JPanel toolbar = new JPanel(MigLayouts.fillX("[][][][][][]push[][pref!]", "[]"));
    configureActionButton(
        addChannelButton,
        "plus",
        message("channelList.action.addManaged.tooltip"),
        message("channelList.action.addManaged.accessible"));
    configureActionButton(
        attachDetachButton,
        "play",
        message("channelList.action.reconnectDisconnect.tooltip"),
        message("channelList.action.reconnectDisconnect.accessible"));
    configureActionButton(
        closeChannelButton,
        "close",
        message("channelList.action.closeManaged.tooltip"),
        message("channelList.action.closeManaged.accessible"));
    configureActionButton(
        detailsButton,
        "eye",
        message("channelList.action.managedDetails.tooltip"),
        message("channelList.action.channelDetails.accessible"));
    configureActionButton(
        moveUpButton,
        "arrow-up",
        message("channelList.action.moveUp.tooltip"),
        message("channelList.action.moveUp.accessible"));
    configureActionButton(
        moveDownButton,
        "arrow-down",
        message("channelList.action.moveDown.tooltip"),
        message("channelList.action.moveDown.accessible"));

    sortModeCombo.setToolTipText(message("channelList.sort.tooltip"));
    sortModeCombo.setRenderer(
        (list, value, index, isSelected, cellHasFocus) -> new JLabel(sortModeLabel(value)));

    addChannelButton.addActionListener(e -> addChannelRequested());
    attachDetachButton.addActionListener(e -> connectDisconnectSelectedRequested());
    closeChannelButton.addActionListener(e -> closeSelectedRequested());
    detailsButton.addActionListener(e -> showDetailsForSelection());
    moveUpButton.addActionListener(e -> moveSelectedBy(-1));
    moveDownButton.addActionListener(e -> moveSelectedBy(+1));
    sortModeCombo.addActionListener(e -> onSortModeChangedByUser());

    toolbar.add(addChannelButton);
    toolbar.add(attachDetachButton);
    toolbar.add(closeChannelButton);
    toolbar.add(detailsButton);
    toolbar.add(moveUpButton);
    toolbar.add(moveDownButton);
    toolbar.add(new JLabel(message("channelList.sort.label")));
    toolbar.add(sortModeCombo, MigConstraints.width(200));

    table.setFillsViewportHeight(true);
    table.setRowSelectionAllowed(true);
    table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    table.setShowHorizontalLines(false);
    table.setShowVerticalLines(false);
    table.setAutoCreateRowSorter(false);
    table.setToolTipText(message("channelList.managed.table.tooltip"));
    table.getTableHeader().setReorderingAllowed(false);
    table.getColumnModel().getColumn(ManagedChannelTableModel.COL_CHANNEL).setPreferredWidth(180);
    table.getColumnModel().getColumn(ManagedChannelTableModel.COL_STATE).setPreferredWidth(110);
    table.getColumnModel().getColumn(ManagedChannelTableModel.COL_USERS).setPreferredWidth(70);
    table
        .getColumnModel()
        .getColumn(ManagedChannelTableModel.COL_NOTIFICATIONS)
        .setPreferredWidth(100);
    table.getColumnModel().getColumn(ManagedChannelTableModel.COL_MODES).setPreferredWidth(100);
    table
        .getColumnModel()
        .getColumn(ManagedChannelTableModel.COL_AUTO_REATTACH)
        .setPreferredWidth(120);
    table
        .getSelectionModel()
        .addListSelectionListener(
            e -> {
              if (!e.getValueIsAdjusting()) {
                updateButtons();
                notifySelectionChanged();
              }
            });
    table.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mouseClicked(MouseEvent e) {
            if (!SwingUtilities.isLeftMouseButton(e) || e.getClickCount() < 2) return;
            showDetailsForSelection();
          }
        });

    model.setOnAutoReattachChanged(
        (channel, enabled) -> {
          ChannelListActions owner = actions.get();
          if (owner != null) owner.setAutoReattach(channel, enabled);
        });

    installRowReorderDnD();

    JPanel north = new JPanel(new BorderLayout(0, 6));
    north.add(toolbar, BorderLayout.NORTH);
    north.add(subtitle, BorderLayout.SOUTH);

    JScrollPane scroll = new JScrollPane(table);
    scroll.setBorder(null);

    add(north, BorderLayout.NORTH);
    add(scroll, BorderLayout.CENTER);

    updateHeader();
    updateButtons();
  }

  /** Switches to another server's channels; a blank id shows none. */
  void showServer(String serverId) {
    this.serverId = normalizeServerId(serverId);
    refreshRows();
  }

  /** Replaces a server's channels, dropping invalid and duplicate names. */
  void setChannels(String sid, List<ManagedChannelRow> rows, ManagedSortMode mode) {
    ArrayList<ManagedChannelRow> normalized = new ArrayList<>();
    if (rows != null) {
      LinkedHashSet<String> seen = new LinkedHashSet<>();
      for (ManagedChannelRow row : rows) {
        if (row == null) continue;
        String channel = normalizeChannel(row.channel());
        if (channel.isEmpty()) continue;
        String key = channel.toLowerCase(Locale.ROOT);
        if (!seen.add(key)) continue;
        normalized.add(
            new ManagedChannelRow(
                channel, row.detached(), row.autoReattach(), row.users(), row.notifications()));
      }
    }

    rowsByServer.put(sid, normalized);
    sortModeByServer.put(sid, mode == null ? ManagedSortMode.CUSTOM : mode);
    if (sid.equals(this.serverId)) {
      refreshRows();
    }
  }

  /** Shows the latest modes if the given server is the one being shown. */
  void refreshModes(String sid) {
    if (sid.equals(serverId)) refreshRows();
  }

  /** Returns the managed channel with this name, ignoring case, or null. */
  ManagedChannelRow find(String sid, String channel) {
    String needle = normalizeChannel(channel);
    if (needle.isEmpty()) return null;
    List<ManagedChannelRow> rows = rowsByServer.getOrDefault(sid, new ArrayList<>());
    for (ManagedChannelRow row : rows) {
      if (row == null) continue;
      if (needle.equalsIgnoreCase(normalizeChannel(row.channel()))) return row;
    }
    return null;
  }

  private void refreshRows() {
    String sid = serverId;
    if (sid.isEmpty()) {
      syncingSortModeCombo = true;
      try {
        sortModeCombo.setSelectedItem(ManagedSortMode.CUSTOM);
      } finally {
        syncingSortModeCombo = false;
      }
      model.setRows(List.of());
      updateHeader();
      updateButtons();
      return;
    }

    ManagedSortMode mode = sortModeByServer.getOrDefault(sid, ManagedSortMode.CUSTOM);
    List<ManagedChannelRow> rows = List.copyOf(rowsByServer.getOrDefault(sid, new ArrayList<>()));

    syncingSortModeCombo = true;
    try {
      sortModeCombo.setSelectedItem(mode);
    } finally {
      syncingSortModeCombo = false;
    }

    if (mode == ManagedSortMode.ALPHABETICAL) {
      ArrayList<ManagedChannelRow> sorted = new ArrayList<>(rows);
      sorted.sort((a, b) -> a.channel().compareToIgnoreCase(b.channel()));
      rows = List.copyOf(sorted);
    }
    model.setRows(rows);

    updateHeader();
    updateButtons();
    notifySelectionChanged();
  }

  private void updateHeader() {
    String sid = serverId;
    if (sid.isEmpty()) {
      subtitle.setText(message("channelList.managed.hint"));
      return;
    }
    int total = model.getRowCount();
    int detached = model.detachedCount();
    int attached = Math.max(0, total - detached);
    subtitle.setText(message("channelList.managed.summary", sid, total, attached, detached));
  }

  private void addChannelRequested() {
    String sid = serverId;
    if (sid.isEmpty()) return;
    String channel =
        Objects.toString(
                JOptionPane.showInputDialog(
                    SwingUtilities.getWindowAncestor(this),
                    message("channelList.addChannel.prompt"),
                    message("channelList.addChannel.title"),
                    JOptionPane.PLAIN_MESSAGE),
                "")
            .trim();
    channel = normalizeChannel(channel);
    if (channel.isEmpty()) return;

    ChannelListActions owner = actions.get();
    if (owner != null) owner.addChannel(channel);
  }

  private void connectDisconnectSelectedRequested() {
    int row = table.getSelectedRow();
    if (row < 0) return;
    ManagedChannelRow current = model.rowAt(row);
    if (current == null) return;
    String channel = normalizeChannel(current.channel());
    if (channel.isEmpty()) return;

    if (current.detached()) {
      ChannelListActions owner = actions.get();
      if (owner != null) owner.reconnectChannel(channel);
    } else {
      ChannelListActions owner = actions.get();
      if (owner != null) owner.disconnectChannel(channel);
    }
  }

  private void closeSelectedRequested() {
    int row = table.getSelectedRow();
    if (row < 0) return;
    ManagedChannelRow current = model.rowAt(row);
    if (current == null) return;
    String channel = normalizeChannel(current.channel());
    if (channel.isEmpty()) return;

    int choice =
        JOptionPane.showConfirmDialog(
            SwingUtilities.getWindowAncestor(this),
            message("channelList.closeChannel.message", channel),
            message("channelList.closeChannel.title"),
            JOptionPane.YES_NO_OPTION,
            JOptionPane.WARNING_MESSAGE);
    if (choice != JOptionPane.YES_OPTION) return;

    ChannelListActions owner = actions.get();
    if (owner != null) owner.closeChannel(channel);
  }

  private void moveSelectedBy(int delta) {
    if (currentSortMode() != ManagedSortMode.CUSTOM) return;
    int row = table.getSelectedRow();
    if (row < 0) return;
    int moved = model.moveRelative(row, delta);
    if (moved < 0) return;
    notifyCustomOrderChanged();
    table.getSelectionModel().setSelectionInterval(moved, moved);
    table.scrollRectToVisible(table.getCellRect(moved, 0, true));
    updateButtons();
  }

  private void onSortModeChangedByUser() {
    if (syncingSortModeCombo) return;
    ManagedSortMode mode = currentSortMode();
    String sid = serverId;
    if (sid.isEmpty() || mode == null) return;

    sortModeByServer.put(sid, mode);
    if (mode == ManagedSortMode.ALPHABETICAL) {
      ArrayList<ManagedChannelRow> sorted = new ArrayList<>(model.rowsSnapshot());
      sorted.sort((a, b) -> a.channel().compareToIgnoreCase(b.channel()));
      model.setRows(sorted);
    } else {
      model.setRows(rowsByServer.getOrDefault(sid, new ArrayList<>()));
    }

    ChannelListActions owner = actions.get();
    if (owner != null) owner.setSortMode(mode);
    updateButtons();
  }

  private void notifyCustomOrderChanged() {
    if (currentSortMode() != ManagedSortMode.CUSTOM) return;
    String sid = serverId;
    if (sid.isEmpty()) return;

    ArrayList<ManagedChannelRow> snapshot = new ArrayList<>(model.rowsSnapshot());
    rowsByServer.put(sid, snapshot);

    ArrayList<String> order = new ArrayList<>(snapshot.size());
    for (ManagedChannelRow row : snapshot) {
      String channel = normalizeChannel(row.channel());
      if (channel.isEmpty()) continue;
      order.add(channel);
    }

    ChannelListActions owner = actions.get();
    if (owner != null) owner.setCustomOrder(List.copyOf(order));
  }

  private ManagedSortMode currentSortMode() {
    Object selected = sortModeCombo.getSelectedItem();
    if (selected instanceof ManagedSortMode mode) return mode;
    return ManagedSortMode.CUSTOM;
  }

  private String sortModeLabel(ManagedSortMode mode) {
    if (mode == null) return message("channelList.sort.manual");
    return switch (mode) {
      case ALPHABETICAL -> message("channelList.sort.alphabetical");
      case MOST_RECENT_ACTIVITY -> message("channelList.sort.mostRecentActivity");
      case MOST_UNREAD_MESSAGES -> message("channelList.sort.mostUnreadMessages");
      case MOST_UNREAD_NOTIFICATIONS -> message("channelList.sort.mostUnreadNotifications");
      case CUSTOM -> message("channelList.sort.manual");
    };
  }

  private void updateButtons() {
    int row = table.getSelectedRow();
    boolean hasSelection = row >= 0 && model.rowAt(row) != null;
    ManagedChannelRow selected = hasSelection ? model.rowAt(row) : null;

    if (selected != null && selected.detached()) {
      attachDetachButton.setIcon(SvgIcons.action("play", ACTION_ICON_SIZE));
      attachDetachButton.setDisabledIcon(SvgIcons.actionDisabled("play", ACTION_ICON_SIZE));
      attachDetachButton.setToolTipText(message("channelList.action.reconnect.tooltip"));
      attachDetachButton
          .getAccessibleContext()
          .setAccessibleName(message("channelList.action.reconnect.accessible"));
    } else {
      attachDetachButton.setIcon(SvgIcons.action("pause", ACTION_ICON_SIZE));
      attachDetachButton.setDisabledIcon(SvgIcons.actionDisabled("pause", ACTION_ICON_SIZE));
      attachDetachButton.setToolTipText(message("channelList.action.disconnect.tooltip"));
      attachDetachButton
          .getAccessibleContext()
          .setAccessibleName(message("channelList.action.disconnect.accessible"));
    }

    boolean customMode = currentSortMode() == ManagedSortMode.CUSTOM;
    int total = model.getRowCount();
    addChannelButton.setEnabled(!serverId.isBlank());
    attachDetachButton.setEnabled(hasSelection);
    closeChannelButton.setEnabled(hasSelection);
    detailsButton.setEnabled(hasSelection);
    moveUpButton.setEnabled(customMode && hasSelection && row > 0);
    moveDownButton.setEnabled(customMode && hasSelection && row >= 0 && row < total - 1);
  }

  private void notifySelectionChanged() {
    int row = table.getSelectedRow();
    String channel = "";
    if (row >= 0) {
      ManagedChannelRow selected = model.rowAt(row);
      if (selected != null) {
        channel = normalizeChannel(selected.channel());
      }
    }
    ChannelListActions owner = actions.get();
    if (owner != null && !channel.isEmpty()) owner.managedChannelSelected(channel);
  }

  private void showDetailsForSelection() {
    ManagedChannelRow selected = model.rowAt(table.getSelectedRow());
    if (selected == null || serverId.isBlank()) return;
    showDetails.accept(serverId, selected);
  }

  private void installRowReorderDnD() {
    try {
      table.setDragEnabled(true);
      table.setDropMode(javax.swing.DropMode.INSERT_ROWS);
    } catch (Exception ignored) {
      return;
    }

    class RowTransferHandler extends TransferHandler {
      private final DataFlavor rowFlavor;

      RowTransferHandler() {
        try {
          rowFlavor =
              new DataFlavor(DataFlavor.javaJVMLocalObjectMimeType + ";class=java.lang.Integer");
        } catch (ClassNotFoundException e) {
          throw new RuntimeException(e);
        }
      }

      @Override
      protected Transferable createTransferable(JComponent c) {
        if (!(c instanceof JTable table)) return null;
        int row = table.getSelectedRow();
        if (row < 0) return null;
        final Integer payload = row;
        return new Transferable() {
          @Override
          public DataFlavor[] getTransferDataFlavors() {
            return new DataFlavor[] {rowFlavor};
          }

          @Override
          public boolean isDataFlavorSupported(DataFlavor flavor) {
            return rowFlavor.equals(flavor);
          }

          @Override
          public Object getTransferData(DataFlavor flavor) {
            if (!isDataFlavorSupported(flavor)) return null;
            return payload;
          }
        };
      }

      @Override
      public int getSourceActions(JComponent c) {
        return MOVE;
      }

      @Override
      public boolean canImport(TransferSupport support) {
        if (!support.isDrop()) return false;
        if (!(support.getComponent() instanceof JTable)) return false;
        if (!support.isDataFlavorSupported(rowFlavor)) return false;
        if (currentSortMode() != ManagedSortMode.CUSTOM) return false;
        support.setShowDropLocation(true);
        return true;
      }

      @Override
      public boolean importData(TransferSupport support) {
        if (!canImport(support)) return false;
        if (!(support.getComponent() instanceof JTable table)) return false;
        if (!(support.getDropLocation() instanceof JTable.DropLocation dl)) return false;

        int dropRow = dl.getRow();
        if (dropRow < 0) dropRow = table.getRowCount();

        Integer fromRow;
        try {
          Object payload = support.getTransferable().getTransferData(rowFlavor);
          if (!(payload instanceof Integer i)) return false;
          fromRow = i;
        } catch (Exception ex) {
          return false;
        }

        if (fromRow == dropRow || fromRow + 1 == dropRow) return false;
        int newRow = model.moveRow(fromRow, dropRow);
        if (newRow < 0) return false;

        notifyCustomOrderChanged();
        SwingUtilities.invokeLater(
            () -> {
              if (newRow >= 0 && newRow < model.getRowCount()) {
                table.getSelectionModel().setSelectionInterval(newRow, newRow);
                table.scrollRectToVisible(table.getCellRect(newRow, 0, true));
              }
              updateButtons();
            });
        return true;
      }
    }

    table.setTransferHandler(new RowTransferHandler());
  }

  private String message(String code, Object... args) {
    return messages.text(code, args);
  }
}

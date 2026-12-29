package cafe.woden.ircclient.ui.channellist;

import cafe.woden.ircclient.ui.channellist.ChannelListPanel.ManagedChannelRow;
import cafe.woden.ircclient.ui.localization.UiMessages;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.UnaryOperator;
import javax.swing.table.AbstractTableModel;

/** The managed channels of one server, in the order they are shown. */
final class ManagedChannelTableModel extends AbstractTableModel {
  static final int COL_CHANNEL = 0;
  static final int COL_STATE = 1;
  static final int COL_USERS = 2;
  static final int COL_NOTIFICATIONS = 3;
  static final int COL_MODES = 4;
  static final int COL_AUTO_REATTACH = 5;

  private final UiMessages messages;
  private final UnaryOperator<String> modesOf;
  private final String[] columns;
  private final ArrayList<ManagedChannelRow> rows = new ArrayList<>();
  private BiConsumer<String, Boolean> onAutoReattachChanged;

  /**
   * @param modesOf returns a channel's current modes, or an empty string if they are not known
   */
  ManagedChannelTableModel(UiMessages messages, UnaryOperator<String> modesOf) {
    this.messages = Objects.requireNonNull(messages, "messages");
    this.modesOf = Objects.requireNonNull(modesOf, "modesOf");
    columns =
        new String[] {
          message("channelList.column.channel"),
          message("channelList.column.state"),
          message("channelList.column.users"),
          message("channelList.column.notifications"),
          message("channelList.column.modes"),
          message("channelList.column.autoJoin")
        };
  }

  void setRows(List<ManagedChannelRow> rows) {
    this.rows.clear();
    if (rows != null && !rows.isEmpty()) this.rows.addAll(rows);
    fireTableDataChanged();
  }

  void setOnAutoReattachChanged(BiConsumer<String, Boolean> onAutoReattachChanged) {
    this.onAutoReattachChanged = onAutoReattachChanged;
  }

  List<ManagedChannelRow> rowsSnapshot() {
    return List.copyOf(rows);
  }

  int detachedCount() {
    int count = 0;
    for (ManagedChannelRow row : rows) {
      if (row != null && row.detached()) count++;
    }
    return count;
  }

  ManagedChannelRow rowAt(int row) {
    if (row < 0 || row >= rows.size()) return null;
    return rows.get(row);
  }

  int moveRelative(int row, int delta) {
    int next = row + delta;
    if (row < 0 || row >= rows.size()) return -1;
    if (next < 0 || next >= rows.size()) return -1;
    ManagedChannelRow moving = rows.remove(row);
    rows.add(next, moving);
    fireTableDataChanged();
    return next;
  }

  int moveRow(int fromIndex, int insertBefore) {
    if (fromIndex < 0 || fromIndex >= rows.size()) return -1;
    int boundedInsert = Math.max(0, Math.min(insertBefore, rows.size()));
    ManagedChannelRow moving = rows.remove(fromIndex);
    if (boundedInsert > fromIndex) boundedInsert--;
    boundedInsert = Math.max(0, Math.min(boundedInsert, rows.size()));
    rows.add(boundedInsert, moving);
    fireTableDataChanged();
    return boundedInsert;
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

  @Override
  public Class<?> getColumnClass(int columnIndex) {
    return columnIndex == COL_AUTO_REATTACH ? Boolean.class : String.class;
  }

  @Override
  public boolean isCellEditable(int rowIndex, int columnIndex) {
    return columnIndex == COL_AUTO_REATTACH;
  }

  @Override
  public Object getValueAt(int rowIndex, int columnIndex) {
    if (rowIndex < 0 || rowIndex >= rows.size()) return "";
    ManagedChannelRow row = rows.get(rowIndex);
    if (row == null) return "";
    return switch (columnIndex) {
      case COL_CHANNEL -> row.channel();
      case COL_STATE ->
          row.detached()
              ? message("channelList.state.disconnected")
              : message("channelList.state.connected");
      case COL_USERS -> displayUsers(row);
      case COL_NOTIFICATIONS -> displayNotifications(row);
      case COL_MODES -> displayModes(row);
      case COL_AUTO_REATTACH -> row.autoReattach();
      default -> "";
    };
  }

  @Override
  public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
    if (columnIndex != COL_AUTO_REATTACH) return;
    if (rowIndex < 0 || rowIndex >= rows.size()) return;
    ManagedChannelRow before = rows.get(rowIndex);
    if (before == null) return;
    boolean nextValue = Boolean.TRUE.equals(aValue);
    if (before.autoReattach() == nextValue) return;

    ManagedChannelRow next =
        new ManagedChannelRow(
            before.channel(), before.detached(), nextValue, before.users(), before.notifications());
    rows.set(rowIndex, next);
    fireTableCellUpdated(rowIndex, columnIndex);

    BiConsumer<String, Boolean> cb = onAutoReattachChanged;
    if (cb != null) cb.accept(before.channel(), nextValue);
  }

  private static String displayUsers(ManagedChannelRow row) {
    if (row == null) return "";
    if (row.detached()) return "-";
    return String.valueOf(Math.max(0, row.users()));
  }

  private static String displayNotifications(ManagedChannelRow row) {
    if (row == null) return "0";
    return String.valueOf(Math.max(0, row.notifications()));
  }

  private String displayModes(ManagedChannelRow row) {
    if (row == null) return "";
    String modes = modesOf.apply(row.channel());
    if (!modes.isEmpty()) return modes;
    return message("channelList.value.unknown");
  }

  private String message(String code, Object... args) {
    return messages.text(code, args);
  }
}

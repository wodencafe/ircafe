package cafe.woden.ircclient.ui.channellist;

import cafe.woden.ircclient.ui.channellist.ChannelListPanel.ListEntryRow;
import java.util.ArrayList;
import java.util.List;
import javax.swing.table.AbstractTableModel;

/** The channels one server listed, in the order they arrived. */
final class ServerChannelTableModel extends AbstractTableModel {
  static final int COL_CHANNEL = 0;
  static final int COL_USERS = 1;
  static final int COL_TOPIC = 2;

  private final String[] columns;
  private final ArrayList<ListEntryRow> rows = new ArrayList<>();

  ServerChannelTableModel(String channelColumn, String usersColumn, String topicColumn) {
    this.columns = new String[] {channelColumn, usersColumn, topicColumn};
  }

  void setRows(List<ListEntryRow> rows) {
    this.rows.clear();
    if (rows != null && !rows.isEmpty()) this.rows.addAll(rows);
    fireTableDataChanged();
  }

  void addRows(List<ListEntryRow> rows) {
    if (rows == null || rows.isEmpty()) return;
    int from = this.rows.size();
    for (ListEntryRow row : rows) {
      if (row == null) continue;
      this.rows.add(row);
    }
    int to = this.rows.size() - 1;
    if (to >= from) {
      fireTableRowsInserted(from, to);
    }
  }

  String channelAt(int row) {
    if (row < 0 || row >= rows.size()) return "";
    ListEntryRow r = rows.get(row);
    return r == null ? "" : r.channel();
  }

  ListEntryRow rowAt(int row) {
    if (row < 0 || row >= rows.size()) return null;
    return rows.get(row);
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
    return columnIndex == COL_USERS ? Integer.class : String.class;
  }

  @Override
  public Object getValueAt(int rowIndex, int columnIndex) {
    if (rowIndex < 0 || rowIndex >= rows.size()) return "";
    ListEntryRow row = rows.get(rowIndex);
    if (row == null) return "";
    return switch (columnIndex) {
      case COL_CHANNEL -> row.channel();
      case COL_USERS -> row.visibleUsers();
      case COL_TOPIC -> row.topic();
      default -> "";
    };
  }
}

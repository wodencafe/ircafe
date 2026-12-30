package cafe.woden.ircclient.ui.interceptors;

import cafe.woden.ircclient.interceptors.api.InterceptorHit;
import cafe.woden.ircclient.ui.localization.UiMessages;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import javax.swing.table.AbstractTableModel;

/** The messages an interceptor caught, one per row. */
final class InterceptorHitsTableModel extends AbstractTableModel {

  private static final UiMessages MESSAGES = UiMessages.bundledDefaults();
  private static final DateTimeFormatter TIME_FMT =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());
  private static final String[] COL_KEYS = {
    "interceptors.hits.column.time",
    "interceptors.hits.column.server",
    "interceptors.hits.column.from",
    "interceptors.hits.column.hostmask",
    "interceptors.hits.column.channel",
    "interceptors.hits.column.why",
    "interceptors.hits.column.event",
    "interceptors.hits.column.message"
  };

  private List<InterceptorHit> rows = List.of();

  @Override
  public int getRowCount() {
    return rows.size();
  }

  @Override
  public int getColumnCount() {
    return COL_KEYS.length;
  }

  @Override
  public String getColumnName(int column) {
    return column >= 0 && column < COL_KEYS.length ? MESSAGES.text(COL_KEYS[column]) : "";
  }

  @Override
  public Object getValueAt(int rowIndex, int columnIndex) {
    if (rowIndex < 0 || rowIndex >= rows.size()) return "";
    InterceptorHit r = rows.get(rowIndex);
    if (r == null) return "";
    return switch (columnIndex) {
      case 0 -> formatTime(r.at());
      case 1 -> r.serverId();
      case 2 -> r.fromNick();
      case 3 -> r.fromHostmask();
      case 4 -> r.channel();
      case 5 -> r.reason();
      case 6 -> r.eventType();
      case 7 -> r.message();
      default -> "";
    };
  }

  InterceptorHit rowAt(int rowIndex) {
    if (rowIndex < 0 || rowIndex >= rows.size()) return null;
    return rows.get(rowIndex);
  }

  void setRows(List<InterceptorHit> rows) {
    this.rows = rows == null ? List.of() : List.copyOf(rows);
    fireTableDataChanged();
  }

  private static String formatTime(Instant at) {
    if (at == null) return "";
    try {
      return TIME_FMT.format(at);
    } catch (Exception ignored) {
      return at.toString();
    }
  }
}

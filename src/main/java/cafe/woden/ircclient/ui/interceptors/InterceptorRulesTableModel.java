package cafe.woden.ircclient.ui.interceptors;

import cafe.woden.ircclient.app.api.InterceptorEventType;
import cafe.woden.ircclient.model.InterceptorRule;
import cafe.woden.ircclient.model.InterceptorRuleMode;
import cafe.woden.ircclient.ui.localization.UiMessages;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import javax.swing.table.AbstractTableModel;

/** An interceptor's trigger rules, one per row. */
final class InterceptorRulesTableModel extends AbstractTableModel {

  private static final UiMessages MESSAGES = UiMessages.bundledDefaults();
  private static final String[] COL_KEYS = {
    "interceptors.rules.column.on",
    "interceptors.rules.column.why",
    "interceptors.rules.column.events",
    "interceptors.rules.column.message",
    "interceptors.rules.column.nick",
    "interceptors.rules.column.hostmask"
  };
  private final List<InterceptorRule> rows = new ArrayList<>();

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
    return column >= 0 && column < COL_KEYS.length ? message(COL_KEYS[column]) : "";
  }

  @Override
  public Class<?> getColumnClass(int columnIndex) {
    return columnIndex == 0 ? Boolean.class : String.class;
  }

  @Override
  public boolean isCellEditable(int rowIndex, int columnIndex) {
    return false;
  }

  @Override
  public Object getValueAt(int rowIndex, int columnIndex) {
    if (rowIndex < 0 || rowIndex >= rows.size()) return "";
    InterceptorRule r = rows.get(rowIndex);
    if (r == null) return "";
    return switch (columnIndex) {
      case 0 -> r.enabled();
      case 1 -> r.label();
      case 2 -> describeEvents(r.eventTypesCsv());
      case 3 -> summarizeDimension(r.messageMode(), r.messagePattern());
      case 4 -> summarizeDimension(r.nickMode(), r.nickPattern());
      case 5 -> summarizeDimension(r.hostmaskMode(), r.hostmaskPattern());
      default -> "";
    };
  }

  void setRows(List<InterceptorRule> rules) {
    rows.clear();
    if (rules != null) {
      for (InterceptorRule r : rules) {
        if (r == null) continue;
        rows.add(r);
      }
    }
    fireTableDataChanged();
  }

  int addRule(InterceptorRule rule) {
    if (rule == null) return -1;
    rows.add(rule);
    int row = rows.size() - 1;
    fireTableRowsInserted(row, row);
    return row;
  }

  InterceptorRule ruleAt(int row) {
    if (row < 0 || row >= rows.size()) return null;
    return rows.get(row);
  }

  void setRule(int row, InterceptorRule updated) {
    if (row < 0 || row >= rows.size() || updated == null) return;
    rows.set(row, updated);
    fireTableRowsUpdated(row, row);
  }

  void removeRow(int row) {
    if (row < 0 || row >= rows.size()) return;
    rows.remove(row);
    fireTableRowsDeleted(row, row);
  }

  List<InterceptorRule> snapshot() {
    return List.copyOf(rows);
  }

  private static String summarizeDimension(InterceptorRuleMode mode, String pattern) {
    if (mode == InterceptorRuleMode.ALL) return message("interceptors.rules.summary.any");
    String p = Objects.toString(pattern, "").trim();
    if (p.isEmpty()) return message("interceptors.rules.summary.any");
    return InterceptorModes.label(mode) + ": " + p;
  }

  private static String describeEvents(String rawCsv) {
    String raw = Objects.toString(rawCsv, "").trim();
    if (raw.isEmpty()) return message(InterceptorRuleForm.ANY_EVENT_KEY);

    String[] parts = raw.split("[,\\n;]");
    ArrayList<String> labels = new ArrayList<>(parts.length);
    for (String part : parts) {
      String token = Objects.toString(part, "").trim();
      if (token.isEmpty()) continue;
      InterceptorEventType type = resolveEventType(token);
      labels.add(type != null ? type.toString() : token);
    }
    if (labels.isEmpty()) return message(InterceptorRuleForm.ANY_EVENT_KEY);
    return String.join(", ", labels);
  }

  private static InterceptorEventType resolveEventType(String raw) {
    String value = Objects.toString(raw, "").trim();
    if (value.isEmpty()) return null;

    InterceptorEventType byToken = InterceptorEventType.fromToken(value);
    if (byToken != null) return byToken;

    String foldedValue = foldEventLabel(value);
    for (InterceptorEventType type : InterceptorEventType.values()) {
      if (type == null) continue;
      if (value.equalsIgnoreCase(type.toString())) return type;
      if (foldedValue.equals(foldEventLabel(type.toString()))) return type;
    }
    return null;
  }

  private static String foldEventLabel(String raw) {
    String value = Objects.toString(raw, "").trim().toLowerCase(Locale.ROOT);
    if (value.isEmpty()) return "";
    value = value.replace('-', ' ').replace('_', ' ');
    return value.replaceAll("\\s+", " ").trim();
  }

  private static String message(String code, Object... args) {
    return MESSAGES.text(code, args);
  }
}

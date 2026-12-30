package cafe.woden.ircclient.ui.logviewer;

import cafe.woden.ircclient.logging.viewer.ChatLogViewerRow;
import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.util.PopupMenuThemeSupport;
import java.awt.Component;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableColumn;
import javax.swing.table.TableColumnModel;
import javax.swing.table.TableRowSorter;

/** Table of log search results, newest first, with columns the user can show and hide. */
final class LogTable {

  private static final LogColumn[] COLUMNS = LogColumn.values();

  private final Model model = new Model();
  private final JTable table = new JTable(model);
  private final TableRowSorter<Model> sorter = new TableRowSorter<>(model);
  private final List<TableColumn> tableColumns =
      List.copyOf(Collections.list(table.getColumnModel().getColumns()));

  /**
   * @param onOpen receives a row the user double-clicks
   */
  LogTable(Consumer<ChatLogViewerRow> onOpen) {
    table.setFillsViewportHeight(true);
    table.setRowSelectionAllowed(true);
    table.setShowHorizontalLines(false);
    table.setShowVerticalLines(false);
    table.getTableHeader().setReorderingAllowed(false);
    table
        .getTableHeader()
        .setToolTipText(UiMessages.bundledDefaults().text("logViewer.tooltip.sortColumn"));

    table.setRowSorter(sorter);
    sorter.setSortsOnUpdates(true);
    sorter.setSortKeys(
        List.of(new RowSorter.SortKey(LogColumn.TIME.ordinal(), SortOrder.DESCENDING)));

    for (LogColumn column : COLUMNS) {
      tableColumns.get(column.ordinal()).setPreferredWidth(column.preferredWidth());
      if (column.optional()) setVisible(column, false);
    }

    table.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mouseClicked(MouseEvent e) {
            if (!SwingUtilities.isLeftMouseButton(e) || e.getClickCount() != 2) return;
            int viewRow = table.rowAtPoint(e.getPoint());
            if (viewRow < 0) return;
            table.setRowSelectionInterval(viewRow, viewRow);
            onOpen.accept(model.rows.get(table.convertRowIndexToModel(viewRow)));
          }
        });
  }

  JTable component() {
    return table;
  }

  boolean isEmpty() {
    return model.rows.isEmpty();
  }

  void setRows(List<ChatLogViewerRow> rows) {
    model.rows = List.copyOf(rows);
    model.fireTableDataChanged();
  }

  boolean isVisible(LogColumn column) {
    return table.convertColumnIndexToView(column.ordinal()) >= 0;
  }

  /** Shows or hides a column. A shown column goes back to its usual place and width. */
  void setVisible(LogColumn column, boolean visible) {
    if (visible == isVisible(column)) return;
    TableColumnModel shown = table.getColumnModel();
    TableColumn tableColumn = tableColumns.get(column.ordinal());
    if (!visible) {
      shown.removeColumn(tableColumn);
      return;
    }
    int position =
        (int)
            Collections.list(shown.getColumns()).stream()
                .filter(other -> other.getModelIndex() < column.ordinal())
                .count();
    shown.addColumn(tableColumn);
    shown.moveColumn(shown.getColumnCount() - 1, position);
    tableColumn.setPreferredWidth(column.preferredWidth());
  }

  void showColumnsMenu(Component invoker) {
    JPopupMenu menu = new JPopupMenu();
    for (LogColumn column : COLUMNS) {
      if (!column.optional()) continue;
      JCheckBoxMenuItem item = new JCheckBoxMenuItem(column.title(), isVisible(column));
      item.addActionListener(e -> setVisible(column, item.isSelected()));
      menu.add(item);
    }
    PopupMenuThemeSupport.prepareForDisplay(menu);
    menu.show(invoker, 0, invoker.getHeight());
  }

  private static final class Model extends AbstractTableModel {
    private List<ChatLogViewerRow> rows = List.of();

    @Override
    public int getRowCount() {
      return rows.size();
    }

    @Override
    public int getColumnCount() {
      return COLUMNS.length;
    }

    @Override
    public String getColumnName(int column) {
      return COLUMNS[column].title();
    }

    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
      return COLUMNS[columnIndex].valueOf(rows.get(rowIndex));
    }
  }
}

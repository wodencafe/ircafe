package cafe.woden.ircclient.ui.interceptors;

import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.util.CsvFile;
import java.io.File;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;

/** Saves rows of the hits table to a CSV file the user chooses, as sorted on screen. */
final class InterceptorHitsExporter {

  private static final UiMessages MESSAGES = UiMessages.bundledDefaults();
  private static final DateTimeFormatter FILE_TIME_FMT =
      DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT).withZone(ZoneId.systemDefault());

  private final JTable table;
  private final Consumer<String> status;

  /**
   * @param status shows the user how the export went
   */
  InterceptorHitsExporter(JTable table, Consumer<String> status) {
    this.table = table;
    this.status = status;
  }

  void exportAll(String serverId, String interceptorId) {
    int[] viewRows = IntStream.range(0, table.getRowCount()).toArray();
    if (viewRows.length == 0) {
      status.accept(message("interceptors.status.noHitsToExport"));
      return;
    }
    export(
        viewRows,
        message("interceptors.export.dialogTitle.all"),
        defaultFileName("", serverId, interceptorId));
  }

  void exportSelected(String serverId, String interceptorId) {
    int[] viewRows = table.getSelectedRows();
    if (viewRows.length == 0) {
      status.accept(message("interceptors.status.noSelectedHitsToExport"));
      return;
    }
    export(
        viewRows,
        message("interceptors.export.dialogTitle.selected"),
        defaultFileName("-selected", serverId, interceptorId));
  }

  private void export(int[] viewRows, String dialogTitle, String defaultFileName) {
    JFileChooser chooser = new JFileChooser();
    chooser.setDialogTitle(dialogTitle);
    chooser.setFileFilter(
        new FileNameExtensionFilter(message("interceptors.export.csvFilter"), "csv"));
    chooser.setAcceptAllFileFilterUsed(true);
    chooser.setSelectedFile(new File(defaultFileName));

    int result = chooser.showSaveDialog(SwingUtilities.getWindowAncestor(table));
    if (result != JFileChooser.APPROVE_OPTION) return;
    File selected = chooser.getSelectedFile();
    if (selected == null) return;

    Path path = CsvFile.withExtension(selected.toPath());
    try {
      CsvFile.write(path, lines(table, viewRows));
      status.accept(
          message("interceptors.status.exportedHits", viewRows.length, path.toAbsolutePath()));
    } catch (Exception ex) {
      String msg = Objects.toString(ex.getMessage(), ex.getClass().getSimpleName());
      status.accept(message("interceptors.status.exportFailed", msg));
      JOptionPane.showMessageDialog(
          SwingUtilities.getWindowAncestor(table),
          message("interceptors.export.error.message", msg),
          message("interceptors.export.error.title"),
          JOptionPane.ERROR_MESSAGE);
    }
  }

  /** Returns the column names, then the given rows, in the order shown on screen. */
  static List<List<String>> lines(JTable table, int... viewRows) {
    int columns = table.getColumnCount();
    List<List<String>> lines = new ArrayList<>(viewRows.length + 1);
    lines.add(IntStream.range(0, columns).mapToObj(table::getColumnName).toList());
    for (int viewRow : viewRows) {
      lines.add(
          IntStream.range(0, columns)
              .mapToObj(column -> Objects.toString(table.getValueAt(viewRow, column), ""))
              .toList());
    }
    return lines;
  }

  private static String defaultFileName(String suffix, String serverId, String interceptorId) {
    return "ircafe-interceptor-hits%s-%s-%s-%s.csv"
        .formatted(
            suffix,
            fileNamePart(serverId, "server"),
            fileNamePart(interceptorId, "interceptor"),
            FILE_TIME_FMT.format(Instant.now()));
  }

  private static String fileNamePart(String id, String fallback) {
    return id.isBlank() ? fallback : id.replaceAll("[^A-Za-z0-9._-]+", "_");
  }

  private static String message(String code, Object... args) {
    return MESSAGES.text(code, args);
  }
}

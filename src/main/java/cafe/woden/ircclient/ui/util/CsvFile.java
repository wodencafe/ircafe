package cafe.woden.ircclient.ui.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javax.swing.JTable;

/** Writes tables of text as comma-separated values. */
public final class CsvFile {

  private CsvFile() {}

  /** Returns the path with ".csv" added to its file name, unless it already ends that way. */
  public static Path withExtension(Path path) {
    String fileName = path.getFileName() == null ? "" : path.getFileName().toString();
    if (fileName.toLowerCase(Locale.ROOT).endsWith(".csv")) return path;
    return path.resolveSibling(fileName + ".csv");
  }

  /** Writes one line per row in UTF-8, replacing any existing file and creating its folder. */
  public static void write(Path path, List<List<String>> rows) throws IOException {
    if (path.getParent() != null) {
      Files.createDirectories(path.getParent());
    }
    try (var out = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
      for (List<String> row : rows) {
        out.write(line(row));
        out.newLine();
      }
    }
  }

  /**
   * Returns the column names, then the given rows, in the order shown on screen. Rows the table no
   * longer has are left out, as it can change while the user picks a file.
   */
  public static List<List<String>> rows(JTable table, int... viewRows) {
    int columns = table.getColumnCount();
    List<List<String>> rows = new ArrayList<>(viewRows.length + 1);
    rows.add(IntStream.range(0, columns).mapToObj(table::getColumnName).toList());
    for (int viewRow : viewRows) {
      if (viewRow >= table.getRowCount()) continue;
      rows.add(
          IntStream.range(0, columns)
              .mapToObj(column -> Objects.toString(table.getValueAt(viewRow, column), ""))
              .toList());
    }
    return rows;
  }

  /** Returns one row as text, without a line ending. */
  public static String line(List<String> cells) {
    return cells.stream().map(CsvFile::cell).collect(Collectors.joining(","));
  }

  private static String cell(String value) {
    boolean needsQuotes =
        value.indexOf(',') >= 0
            || value.indexOf('"') >= 0
            || value.indexOf('\n') >= 0
            || value.indexOf('\r') >= 0;
    return needsQuotes ? '"' + value.replace("\"", "\"\"") + '"' : value;
  }
}

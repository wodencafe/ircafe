package cafe.woden.ircclient.ui.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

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

  static String line(List<String> cells) {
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

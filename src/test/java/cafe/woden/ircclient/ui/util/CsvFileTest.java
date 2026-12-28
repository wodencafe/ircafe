package cafe.woden.ircclient.ui.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.swing.JTable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CsvFileTest {

  @TempDir Path folder;

  @Test
  void quotesOnlyCellsThatNeedIt() {
    assertEquals(
        "plain,\"a,b\",\"say \"\"hi\"\"\",\"two\nlines\",",
        CsvFile.line(List.of("plain", "a,b", "say \"hi\"", "two\nlines", "")));
  }

  @Test
  void createsTheFolderAndReplacesTheFile() throws Exception {
    Path path = folder.resolve("new").resolve("out.csv");

    CsvFile.write(path, List.of(List.of("first"), List.of("longer than the second file")));
    CsvFile.write(path, List.of(List.of("name", "é"), List.of("a", "b")));

    assertEquals(List.of("name,é", "a,b"), Files.readAllLines(path));
  }

  @Test
  void addsTheExtensionWhenMissing() {
    assertEquals(Path.of("dir", "hits.csv"), CsvFile.withExtension(Path.of("dir", "hits")));
    assertEquals(Path.of("dir", "hits.CSV"), CsvFile.withExtension(Path.of("dir", "hits.CSV")));
  }

  @Test
  void readsTheTableAsShownAndSkipsRowsThatAreGone() {
    JTable table =
        new JTable(new Object[][] {{"a", 1}, {null, 2}, {"c", 3}}, new Object[] {"Name", "Number"});
    table.moveColumn(1, 0);

    assertEquals(
        List.of(List.of("Number", "Name"), List.of("3", "c"), List.of("2", "")),
        CsvFile.rows(table, 2, 1, 3));
  }
}

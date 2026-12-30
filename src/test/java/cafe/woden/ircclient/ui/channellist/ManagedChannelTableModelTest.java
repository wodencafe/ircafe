package cafe.woden.ircclient.ui.channellist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cafe.woden.ircclient.ui.channellist.ChannelListPanel.ManagedChannelRow;
import cafe.woden.ircclient.ui.localization.UiMessages;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ManagedChannelTableModelTest {

  private final ManagedChannelTableModel model =
      new ManagedChannelTableModel(
          UiMessages.bundledDefaults(), channel -> "#a".equals(channel) ? "+nt" : "");

  @Test
  void droppingARowInsertsItBeforeTheTargetRow() {
    assertEquals(1, drop(0, 2));
    assertEquals(List.of("#b", "#a", "#c"), order());

    assertEquals(2, drop(0, 3));
    assertEquals(List.of("#b", "#c", "#a"), order());

    assertEquals(0, drop(2, 0));
    assertEquals(List.of("#c", "#a", "#b"), order());

    assertEquals(2, drop(0, 99));
    assertEquals(List.of("#b", "#c", "#a"), order());

    assertEquals(-1, drop(3, 0));
    assertEquals(List.of("#a", "#b", "#c"), order());
  }

  @Test
  void movingARowStopsAtEitherEnd() {
    reset();
    assertEquals(-1, model.moveRelative(0, -1));
    assertEquals(-1, model.moveRelative(2, 1));
    assertEquals(-1, model.moveRelative(-1, 1));
    assertEquals(List.of("#a", "#b", "#c"), order());

    assertEquals(1, model.moveRelative(2, -1));
    assertEquals(List.of("#a", "#c", "#b"), order());
  }

  @Test
  void onlyReportsRealAutoJoinChanges() {
    ArrayList<String> changes = new ArrayList<>();
    model.setOnAutoReattachChanged((channel, enabled) -> changes.add(channel + "=" + enabled));
    reset();
    int column = ManagedChannelTableModel.COL_AUTO_REATTACH;

    assertTrue(model.isCellEditable(0, column));
    assertFalse(model.isCellEditable(0, ManagedChannelTableModel.COL_CHANNEL));
    model.setValueAt(true, 0, column);
    model.setValueAt("#renamed", 0, ManagedChannelTableModel.COL_CHANNEL);
    assertEquals(List.of(), changes);

    model.setValueAt(false, 0, column);
    assertEquals(List.of("#a=false"), changes);
    assertEquals(new ManagedChannelRow("#a", false, false, 4, 1), model.rowAt(0));
  }

  @Test
  void showsKnownModes() {
    reset();
    assertEquals("+nt", model.getValueAt(0, ManagedChannelTableModel.COL_MODES));
    assertEquals("(Unknown)", model.getValueAt(1, ManagedChannelTableModel.COL_MODES));
  }

  private int drop(int from, int before) {
    reset();
    return model.moveRow(from, before);
  }

  private void reset() {
    model.setRows(
        List.of(
            new ManagedChannelRow("#a", false, true, 4, 1),
            new ManagedChannelRow("#b", false, true),
            new ManagedChannelRow("#c", true, true)));
  }

  private List<String> order() {
    return model.rowsSnapshot().stream().map(ManagedChannelRow::channel).toList();
  }
}

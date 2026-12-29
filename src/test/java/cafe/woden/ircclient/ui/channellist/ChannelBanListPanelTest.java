package cafe.woden.ircclient.ui.channellist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.ui.channellist.ChannelListPanel.BanListEntryRow;
import cafe.woden.ircclient.ui.channellist.ChannelListPanel.BanListSnapshot;
import cafe.woden.ircclient.ui.localization.UiMessages;
import java.awt.Component;
import java.awt.Container;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

class ChannelBanListPanelTest {

  private static final BanListSnapshot TWO_BANS =
      new BanListSnapshot(
          List.of(
              new BanListEntryRow("*!*@one", "alice", "today"),
              new BanListEntryRow("*!*@two", "bob", "yesterday")),
          "");

  private final ChannelListActions actions = mock(ChannelListActions.class);
  private final ChannelDetailsPrompts prompts = mock(ChannelDetailsPrompts.class);
  private ChannelListActions owner = actions;
  private boolean canEdit = true;

  @Test
  void showsTheBansItAlreadyHas() throws Exception {
    onEdt(
        () -> {
          when(actions.banList("libera", "#ircafe")).thenReturn(TWO_BANS);

          ChannelBanListPanel panel = panel();

          JTable table = find(panel, JTable.class, "");
          assertEquals(2, table.getRowCount());
          assertEquals("*!*@one", table.getValueAt(0, 0));
          assertEquals("alice", table.getValueAt(0, 1));
          assertEquals("today", table.getValueAt(0, 2));
          assertEquals("Loaded 2 cached ban entries.", status(panel));
        });
  }

  @Test
  void explainsWhyThereAreNoBansToShow() throws Exception {
    onEdt(
        () -> {
          assertTrue(status(panel()).startsWith("No ban entries cached."));

          when(actions.banList(any(), any()))
              .thenReturn(new BanListSnapshot(List.of(), "End of ban list"));
          assertEquals("End of ban list", status(panel()));

          when(actions.banList(any(), any())).thenThrow(new IllegalStateException("offline"));
          assertEquals("Ban list unavailable.", status(panel()));

          owner = null;
          assertEquals("Ban-list integration is not available.", status(panel()));
        });
  }

  @Test
  void keepsTheOldBansUntilARequestedRefreshArrives() throws Exception {
    onEdt(
        () -> {
          when(actions.banList(any(), any())).thenReturn(TWO_BANS);
          ChannelBanListPanel panel = panel();
          JTable table = find(panel, JTable.class, "");

          button(panel, "Refresh ban list").doClick();
          verify(actions).refreshBanList("libera", "#ircafe");
          assertTrue(status(panel).startsWith("Requested MODE +b..."));

          when(actions.banList(any(), any())).thenReturn(BanListSnapshot.empty());
          panel.refresh();
          assertEquals(2, table.getRowCount());
          assertTrue(status(panel).startsWith("Requested MODE +b..."));

          when(actions.banList(any(), any()))
              .thenReturn(new BanListSnapshot(List.of(new BanListEntryRow("*!*@new", "", "")), ""));
          panel.refresh();
          assertEquals(1, table.getRowCount());
          assertEquals("Loaded 1 cached ban entry.", status(panel));

          when(actions.banList(any(), any())).thenReturn(BanListSnapshot.empty());
          panel.refresh();
          assertEquals(0, table.getRowCount());
        });
  }

  @Test
  void onlyOffersAllowedActionsWhenFirstShown() throws Exception {
    onEdt(
        () -> {
          when(actions.banList(any(), any())).thenReturn(TWO_BANS);

          assertButtons(panel(), true, false, false);

          canEdit = false;
          assertButtons(panel(), false, false, false);
        });
  }

  @Test
  void saysWhenARefreshCannotBeRequested() throws Exception {
    onEdt(
        () -> {
          doThrow(new IllegalStateException("offline")).when(actions).refreshBanList(any(), any());
          ChannelBanListPanel panel = panel();

          button(panel, "Refresh ban list").doClick();
          assertEquals("Ban-list refresh is not available.", status(panel));

          panel.refresh();
          assertTrue(status(panel).startsWith("No ban entries cached."));
        });
  }

  @Test
  void editingNeedsPrivilegesAndASelectedBan() throws Exception {
    onEdt(
        () -> {
          when(actions.banList(any(), any())).thenReturn(TWO_BANS);
          ChannelBanListPanel panel = panel();
          JTable table = find(panel, JTable.class, "");

          panel.refresh();
          assertButtons(panel, true, false, false);
          assertEquals("Select a ban entry to edit", button(panel, "Edit ban").getToolTipText());

          table.setRowSelectionInterval(0, 0);
          assertButtons(panel, true, true, true);

          canEdit = false;
          panel.refresh();
          assertButtons(panel, false, false, false);
          assertEquals(
              "Requires owner/admin/op privileges for this channel",
              button(panel, "Add ban").getToolTipText());
        });
  }

  @Test
  void addsTheMaskThatWasEntered() throws Exception {
    onEdt(
        () -> {
          when(prompts.ask("Enter ban mask for #ircafe:", "")).thenReturn("*!*@bad");
          ChannelBanListPanel panel = panel();

          button(panel, "Add ban").doClick();

          InOrder order = inOrder(actions);
          order.verify(actions).setChannelModes("libera", "#ircafe", "+b *!*@bad");
          order.verify(actions).refreshBanList("libera", "#ircafe");
        });
  }

  @Test
  void editingReplacesTheSelectedMask() throws Exception {
    onEdt(
        () -> {
          when(actions.banList(any(), any())).thenReturn(TWO_BANS);
          when(prompts.ask("Edit ban mask for #ircafe:", "*!*@one")).thenReturn("*!*@three");
          ChannelBanListPanel panel = panel();
          JTable table = find(panel, JTable.class, "");
          table.getRowSorter().toggleSortOrder(0);
          table.getRowSorter().toggleSortOrder(0);
          assertEquals("*!*@one", table.getValueAt(1, 0));
          table.setRowSelectionInterval(1, 1);

          button(panel, "Edit ban").doClick();

          InOrder order = inOrder(actions);
          order.verify(actions).setChannelModes("libera", "#ircafe", "-b *!*@one");
          order.verify(actions).setChannelModes("libera", "#ircafe", "+b *!*@three");
          order.verify(actions).refreshBanList("libera", "#ircafe");
        });
  }

  @Test
  void deletesTheSelectedMaskOnlyWhenConfirmed() throws Exception {
    onEdt(
        () -> {
          when(actions.banList(any(), any())).thenReturn(TWO_BANS);
          ChannelBanListPanel panel = panel();
          find(panel, JTable.class, "").setRowSelectionInterval(1, 1);

          button(panel, "Delete ban").doClick();
          verify(prompts).confirm("Remove ban \"*!*@two\" from #ircafe?", "Delete Ban");
          verify(actions, never()).setChannelModes(any(), any(), any());

          when(prompts.confirm(anyString(), anyString())).thenReturn(true);
          button(panel, "Delete ban").doClick();
          verify(actions).setChannelModes("libera", "#ircafe", "-b *!*@two");
          verify(actions).refreshBanList("libera", "#ircafe");
        });
  }

  @Test
  void changesNothingWhenCancelledUnchangedOrNotAllowed() throws Exception {
    onEdt(
        () -> {
          when(actions.banList(any(), any())).thenReturn(TWO_BANS);
          when(prompts.ask(anyString(), anyString())).thenReturn("");
          ChannelBanListPanel panel = panel();
          find(panel, JTable.class, "").setRowSelectionInterval(0, 0);

          button(panel, "Add ban").doClick();
          button(panel, "Edit ban").doClick();
          when(prompts.ask(anyString(), anyString())).thenReturn("*!*@one");
          button(panel, "Edit ban").doClick();

          canEdit = false;
          when(prompts.confirm(anyString(), anyString())).thenReturn(true);
          button(panel, "Add ban").doClick();
          button(panel, "Edit ban").doClick();
          button(panel, "Delete ban").doClick();

          verify(prompts, never()).confirm(any(), any());
          verify(actions, never()).setChannelModes(any(), any(), any());
          verify(actions, never()).refreshBanList(any(), any());
        });
  }

  private ChannelBanListPanel panel() {
    return new ChannelBanListPanel(
        UiMessages.bundledDefaults(),
        new ChannelRequests(() -> owner, (server, channel) -> canEdit),
        prompts,
        "libera",
        "#ircafe");
  }

  private static void assertButtons(
      ChannelBanListPanel panel, boolean add, boolean edit, boolean delete) {
    assertEquals(add, button(panel, "Add ban").isEnabled());
    assertEquals(edit, button(panel, "Edit ban").isEnabled());
    assertEquals(delete, button(panel, "Delete ban").isEnabled());
  }

  private static String status(ChannelBanListPanel panel) {
    JTextArea area = find(panel, JTextArea.class, "");
    assertFalse(area.isEditable());
    return area.getText();
  }

  private static JButton button(ChannelBanListPanel panel, String accessibleName) {
    return find(panel, JButton.class, accessibleName);
  }

  private static <T extends Component> T find(Container parent, Class<T> type, String name) {
    T found = search(parent, type, name);
    if (found == null) throw new AssertionError("No " + type.getSimpleName() + " " + name);
    return found;
  }

  private static <T extends Component> T search(Container parent, Class<T> type, String name) {
    for (Component child : parent.getComponents()) {
      if (type.isInstance(child)
          && (name.isEmpty() || name.equals(child.getAccessibleContext().getAccessibleName()))) {
        return type.cast(child);
      }
      if (child instanceof Container container) {
        T found = search(container, type, name);
        if (found != null) return found;
      }
    }
    return null;
  }

  private static void onEdt(Runnable action) throws Exception {
    SwingUtilities.invokeAndWait(action);
  }
}

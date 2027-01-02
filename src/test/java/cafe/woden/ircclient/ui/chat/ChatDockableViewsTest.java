package cafe.woden.ircclient.ui.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.dcc.api.DccActionHint;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.application.RuntimeEventsPanel;
import cafe.woden.ircclient.ui.chat.ChatDockableWiringSmokeTest.Fixture;
import cafe.woden.ircclient.ui.dcc.DccTransfersPanel;
import cafe.woden.ircclient.ui.ignore.IgnoresPanel;
import cafe.woden.ircclient.ui.monitor.MonitorPanel;
import cafe.woden.ircclient.ui.notifications.NotificationsPanel;
import io.reactivex.rxjava3.processors.PublishProcessor;
import io.reactivex.rxjava3.subscribers.TestSubscriber;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.text.DefaultStyledDocument;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Uses the views that the main chat dock shows in place of a chat. */
class ChatDockableViewsTest {

  private static final TargetRef CHANNEL = new TargetRef("libera", "#ircafe");

  private Fixture fixture;
  private ChatDockable chat;
  private TestSubscriber<String> commands;
  private TestSubscriber<TargetRef> activated;

  @BeforeEach
  void openDock() throws Exception {
    fixture = ChatDockableWiringSmokeTest.createFixture();
    chat = fixture.chat();
    when(fixture.transcripts().document(any())).thenReturn(new DefaultStyledDocument());
    when(fixture.transcripts().readMarkerJumpOffset(any())).thenReturn(-1);
    doAnswer(
            call -> {
              chat.setActiveTarget(call.getArgument(0));
              return null;
            })
        .when(fixture.serverTree())
        .selectTarget(any());
    commands = fixture.outboundBus().stream().test();
    activated = fixture.activationBus().stream().test();
  }

  @AfterEach
  void closeDock() throws Exception {
    commands.cancel();
    activated.cancel();
    fixture.shutdown();
  }

  @Test
  void showsTheViewOfTheSelectedTarget() throws Exception {
    String transcript = shownView();
    Map<TargetRef, String> expected = new LinkedHashMap<>();
    expected.put(TargetRef.notifications("libera"), "NotificationsPanel");
    expected.put(TargetRef.channelList("libera"), "ChannelListPanel");
    expected.put(TargetRef.memoServ("libera"), "MemoServPanel");
    expected.put(TargetRef.ignores("libera"), "IgnoresPanel");
    expected.put(TargetRef.dccTransfers("libera"), "DccTransfersPanel");
    expected.put(TargetRef.monitorGroup("libera"), "MonitorPanel");
    expected.put(TargetRef.logViewer("libera"), "LogViewerPanel");
    expected.put(TargetRef.interceptorsGroup("libera"), "InterceptorPanel");
    expected.put(TargetRef.applicationUnhandledErrors(), "Unhandled Errors");
    expected.put(TargetRef.applicationAssertjSwing(), "AssertJ Swing");
    expected.put(TargetRef.applicationJhiccup(), "jHiccup");
    expected.put(TargetRef.applicationInboundDedup(), "InboundDedupDiagnosticsPanel");
    expected.put(TargetRef.applicationPlugins(), "Plugins");
    expected.put(TargetRef.applicationJfr(), "JfrDiagnosticsPanel");
    expected.put(TargetRef.applicationSpring(), "Spring Events");
    expected.put(TargetRef.applicationTerminal(), "TerminalDockable");
    expected.put(CHANNEL, transcript);

    Map<TargetRef, String> shown = new LinkedHashMap<>();
    for (TargetRef target : expected.keySet()) {
      show(target);
      shown.put(target, shownView());
    }

    assertEquals(expected, shown);
  }

  @Test
  void opensTheChannelOfAClickedNotification() throws Exception {
    fixture.notificationStore().recordHighlight(CHANNEL, "alice", "hi ircafe", "m-1");
    show(TargetRef.notifications("libera"));

    run(() -> {
      JTable table = find(find(chat, NotificationsPanel.class), JTable.class);
      int column = 0;
      while (!"#ircafe".equals(String.valueOf(table.getValueAt(0, column)))) column++;
      Rectangle cell = table.getCellRect(0, column, false);
      table.dispatchEvent(
          new MouseEvent(
              table,
              MouseEvent.MOUSE_CLICKED,
              0,
              0,
              cell.x + 2,
              cell.y + 2,
              1,
              false,
              MouseEvent.BUTTON1));
    });

    assertEquals("#ircafe", onEdt(chat::getTabText));
  }

  @Test
  void jumpsToTheMessageOfANotification() throws Exception {
    when(fixture.transcripts().messageOffsetById(any(), anyString())).thenReturn(0);
    fixture.notificationStore().recordHighlight(CHANNEL, "alice", "hi ircafe", "m-1");
    show(TargetRef.notifications("libera"));

    run(() -> {
      NotificationsPanel panel = find(chat, NotificationsPanel.class);
      find(panel, JTable.class).setRowSelectionInterval(0, 0);
      jumpToMessageItem(panel).doClick(0);
    });
    run(() -> {});

    assertEquals("#ircafe", onEdt(chat::getTabText));
    verify(fixture.transcripts()).messageOffsetById(CHANNEL, "m-1");
  }

  @Test
  void sendsMonitorAndFileTransferCommandsForTheirServer() throws Exception {
    TargetRef monitor = TargetRef.monitorGroup("libera");
    show(monitor);
    run(() -> button(find(chat, MonitorPanel.class), "monitor.refreshButton").doClick(0));
    run(() -> {});
    commands.assertValues("/monitor list");
    activated.assertValues(monitor);

    TargetRef transfers = TargetRef.dccTransfers("libera");
    fixture
        .dccTransferStore()
        .upsert("libera", "1", "alice", "file", "offered", "a.txt", null, DccActionHint.GET_FILE);
    show(transfers);
    run(() -> {
      DccTransfersPanel panel = find(chat, DccTransfersPanel.class);
      find(panel, JTable.class).setRowSelectionInterval(0, 0);
      button(panel, "Get File").doClick(0);
    });
    commands.assertValues("/monitor list", "/dcc get alice");
    activated.assertValues(monitor, transfers);
  }

  @Test
  void opensTheIgnoreListsOfTheShownNetwork() throws Exception {
    show(TargetRef.ignores("quassel", "libera"));
    run(() -> find(find(chat, IgnoresPanel.class), JButton.class).doClick(0));

    verify(fixture.ignoreListDialog())
        .open(any(), eq(TargetRef.withNetworkQualifier("quassel", "libera")));
  }

  @Test
  void followsChangesElsewhereOnlyUntilItIsClosed() throws Exception {
    assertEquals(List.of(true, true, true), followed());
    run(chat::shutdown);
    assertEquals(List.of(false, false, false), followed());
  }

  private List<Boolean> followed() {
    return fixture.changesElsewhere().stream().map(PublishProcessor::hasSubscribers).toList();
  }

  private void show(TargetRef target) throws Exception {
    run(() -> chat.setActiveTarget(target));
    run(() -> {});
  }

  /** Returns the class of the shown view, or its title if several views share the class. */
  private String shownView() throws Exception {
    return onEdt(() -> {
      Component shown =
          Arrays.stream(cards(chat).getComponents())
              .filter(Component::isVisible)
              .reduce((a, b) -> {
                throw new AssertionError("two views shown");
              })
              .orElseThrow();
      return shown instanceof RuntimeEventsPanel
          ? find(shown, JLabel.class).getText()
          : shown.getClass().getSimpleName();
    });
  }

  private static Container cards(Container parent) {
    for (Component child : parent.getComponents()) {
      if (child instanceof Container cards && cards.getLayout() instanceof CardLayout) return cards;
    }
    throw new AssertionError("no views");
  }

  private static <T extends Component> T find(Component root, Class<T> type) {
    return ChatDockableWiringSmokeTest.findByType(root, type);
  }

  private static JButton button(Component root, String nameOrText) {
    if (root instanceof JButton button
        && (nameOrText.equals(button.getName()) || nameOrText.equals(button.getText()))) {
      return button;
    }
    if (root instanceof Container container) {
      for (Component child : container.getComponents()) {
        JButton found = button(child, nameOrText);
        if (found != null) return found;
      }
    }
    return null;
  }

  private static JMenuItem jumpToMessageItem(NotificationsPanel panel) {
    try {
      Field field = NotificationsPanel.class.getDeclaredField("jumpToMessageMenuItem");
      field.setAccessible(true);
      return (JMenuItem) field.get(panel);
    } catch (ReflectiveOperationException e) {
      throw new AssertionError(e);
    }
  }

  private static void run(Runnable action) throws Exception {
    onEdt(() -> {
      action.run();
      return null;
    });
  }

  private static <T> T onEdt(Callable<T> action) throws Exception {
    FutureTask<T> task = new FutureTask<>(action);
    SwingUtilities.invokeLater(task);
    return task.get();
  }
}

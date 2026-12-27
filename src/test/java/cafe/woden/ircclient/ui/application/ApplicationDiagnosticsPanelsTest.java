package cafe.woden.ircclient.ui.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.config.api.InstalledPluginsPort;
import cafe.woden.ircclient.diagnostics.api.ApplicationDiagnosticsPort;
import cafe.woden.ircclient.diagnostics.api.RuntimeDiagnosticEvent;
import cafe.woden.ircclient.diagnostics.api.SpringRuntimeEventsPort;
import cafe.woden.ircclient.ui.localization.UiMessages;
import io.reactivex.rxjava3.core.Flowable;
import java.awt.Component;
import java.awt.Container;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class ApplicationDiagnosticsPanelsTest {

  private static final String DEDUP_RECORD =
      "InboundMessageDedupDiagnostics[serverId=libera, target=#java, eventType=ChannelMessage,"
          + " suppressedCount=2, suppressedTotal=5, messageIdSample=abc]";

  private final ApplicationDiagnosticsPort application = mock(ApplicationDiagnosticsPort.class);
  private final SpringRuntimeEventsPort spring = mock(SpringRuntimeEventsPort.class);

  @Test
  void eachPanelShowsItsOwnFeed() throws Exception {
    stubFeeds();

    onEdt(
        () -> {
          ApplicationDiagnosticsPanels panels = create();

          assertPanel(panels.unhandledErrors(), "Unhandled Errors", "error");
          assertPanel(panels.assertjSwing(), "AssertJ Swing", "assertj");
          assertPanel(panels.jhiccup(), "jHiccup", "jhiccup");
          assertPanel(panels.springEvents(), "Spring Events", "context refreshed", DEDUP_RECORD);
          assertTrue(labels(panels.plugins()).contains("Plugins"));
        });
  }

  @Test
  void inboundDedupPanelShowsOnlyDedupEvents() throws Exception {
    stubFeeds();

    onEdt(
        () ->
            assertEquals(
                List.of("libera #java ChannelMessage suppressed=2 (total=5) msgid=abc"),
                summaries(create().inboundDedup())));
  }

  @Test
  void clearButtonsClearOnlyTheirOwnFeed() throws Exception {
    stubFeeds();

    onEdt(
        () -> {
          ApplicationDiagnosticsPanels panels = create();

          clearButton(panels.unhandledErrors()).doClick();
          verify(application).clearUnhandledErrorEvents();
          verify(application, never()).clearAssertjSwingEvents();
          verify(application, never()).clearJhiccupEvents();

          clearButton(panels.assertjSwing()).doClick();
          verify(application).clearAssertjSwingEvents();
          verify(application, never()).clearJhiccupEvents();

          clearButton(panels.jhiccup()).doClick();
          verify(application).clearJhiccupEvents();
          verify(spring, never()).clearEvents();

          clearButton(panels.springEvents()).doClick();
          verify(spring).clearEvents();
        });
  }

  @Test
  void missingDiagnosticsPortsLeavePanelsEmpty() throws Exception {
    onEdt(
        () -> {
          ApplicationDiagnosticsPanels panels =
              ApplicationDiagnosticsPanels.create(
                  null, null, null, mock(InstalledPluginsPort.class));

          for (Container panel :
              List.of(
                  panels.unhandledErrors(),
                  panels.assertjSwing(),
                  panels.jhiccup(),
                  panels.inboundDedup(),
                  panels.springEvents())) {
            assertEquals(List.of(), summaries(panel));
          }
          assertFalse(clearButton(panels.unhandledErrors()).isEnabled());
        });
  }

  private ApplicationDiagnosticsPanels create() {
    return ApplicationDiagnosticsPanels.create(
        application, null, spring, mock(InstalledPluginsPort.class));
  }

  private void stubFeeds() {
    when(application.recentUnhandledErrorEvents(anyInt())).thenReturn(List.of(event("error")));
    when(application.recentAssertjSwingEvents(anyInt())).thenReturn(List.of(event("assertj")));
    when(application.recentJhiccupEvents(anyInt())).thenReturn(List.of(event("jhiccup")));
    when(application.unhandledErrorChangeStream()).thenReturn(Flowable.never());
    when(application.assertjSwingChangeStream()).thenReturn(Flowable.never());
    when(application.jhiccupChangeStream()).thenReturn(Flowable.never());
    when(spring.recentEvents(anyInt()))
        .thenReturn(List.of(event("context refreshed"), event(DEDUP_RECORD)));
    when(spring.changeStream()).thenReturn(Flowable.never());
  }

  private static void assertPanel(Container panel, String title, String... summaries) {
    assertTrue(labels(panel).contains(title), () -> "labels: " + labels(panel));
    assertEquals(List.of(summaries), summaries(panel));
  }

  private static RuntimeDiagnosticEvent event(String summary) {
    return new RuntimeDiagnosticEvent(Instant.EPOCH, "INFO", "Test", summary, "");
  }

  private static List<String> labels(Container root) {
    return descendants(root, JLabel.class).stream().map(JLabel::getText).toList();
  }

  private static List<String> summaries(Container root) {
    JTable table = descendants(root, JTable.class).getFirst();
    int column = table.getColumnCount() - 1;
    List<String> out = new ArrayList<>();
    for (int row = 0; row < table.getRowCount(); row++) {
      out.add(String.valueOf(table.getValueAt(row, column)));
    }
    return out;
  }

  private static JButton clearButton(Container root) {
    String name = UiMessages.bundledDefaults().text("runtimeEvents.button.clear.accessibleName");
    return descendants(root, JButton.class).stream()
        .filter(button -> name.equals(button.getAccessibleContext().getAccessibleName()))
        .findFirst()
        .orElseThrow();
  }

  private static <T extends Component> List<T> descendants(Container root, Class<T> type) {
    List<T> out = new ArrayList<>();
    for (Component child : root.getComponents()) {
      if (type.isInstance(child)) out.add(type.cast(child));
      if (child instanceof Container container) out.addAll(descendants(container, type));
    }
    return out;
  }

  private static void onEdt(Runnable action) throws Exception {
    SwingUtilities.invokeAndWait(action);
  }
}

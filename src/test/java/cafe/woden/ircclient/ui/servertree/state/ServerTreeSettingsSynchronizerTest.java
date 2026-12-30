package cafe.woden.ircclient.ui.servertree.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import cafe.woden.ircclient.diagnostics.api.JfrRuntimeEventsPort;
import cafe.woden.ircclient.ui.servertree.view.ServerTreeDisplaySettings;
import cafe.woden.ircclient.ui.settings.UiSettings;
import cafe.woden.ircclient.ui.settings.UiSettingsBus;
import cafe.woden.ircclient.ui.settings.UiSettingsTestFixtures;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.List;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class ServerTreeSettingsSynchronizerTest {

  private final UiSettings withTyping = UiSettingsTestFixtures.defaultSettings();
  private final UiSettings withoutTyping = withTyping.withTypingIndicatorsTreeEnabled(false);
  private final UiSettingsBus bus = UiSettingsTestFixtures.bus(withTyping);
  private final JfrRuntimeEventsPort jfr = mock(JfrRuntimeEventsPort.class);
  private final List<String> events = new ArrayList<>();
  private final ServerTreeSettingsSynchronizer synchronizer =
      new ServerTreeSettingsSynchronizer(
          bus,
          jfr,
          settings -> events.add(settings.typingIndicators() ? "typing on" : "typing off"),
          () -> events.add("clear typing"),
          () -> events.add("refresh tree"),
          () -> events.add("refresh jfr"));

  @Test
  void clearsTypingOnlyWhenTheUserTurnsItOff() throws Exception {
    synchronizer.applyInitialSettings();
    synchronizer.bindListeners();
    assertEquals(List.of("typing on"), take());

    bus.set(withoutTyping);
    assertEquals(List.of("typing off", "clear typing", "refresh tree"), take());

    bus.set(withoutTyping.withTheme("light"));
    assertEquals(List.of("typing off", "refresh tree"), take());

    bus.set(withTyping);
    assertEquals(List.of("typing on", "refresh tree"), take());
  }

  @Test
  void refreshesTheTreeWhenOnlyTheBadgeSizeChanges() throws Exception {
    synchronizer.bindListeners();

    bus.setServerTreeBadgeScalePercent(150);
    assertEquals(List.of("typing on", "refresh tree"), take());

    bus.setServerTreeBadgeScalePercent(150);
    assertEquals(List.of(), take());
  }

  @Test
  void stopsListeningAfterShutdown() throws Exception {
    PropertyChangeListener[] jfrListener = new PropertyChangeListener[1];
    doAnswer(
            call -> {
              jfrListener[0] = call.getArgument(0);
              return null;
            })
        .when(jfr)
        .addStateListener(any());
    synchronizer.bindListeners();
    jfrListener[0].propertyChange(
        new PropertyChangeEvent(this, JfrRuntimeEventsPort.PROP_STATE, null, null));
    jfrListener[0].propertyChange(new PropertyChangeEvent(this, "other", null, null));
    assertEquals(List.of("refresh jfr"), take());

    synchronizer.shutdown();
    bus.set(withoutTyping);
    bus.setServerTreeBadgeScalePercent(150);
    assertEquals(List.of(), take());
    verify(jfr).removeStateListener(jfrListener[0]);
  }

  @Test
  void showsTheDefaultsWithoutASettingsBus() {
    List<ServerTreeDisplaySettings> applied = new ArrayList<>();
    ServerTreeSettingsSynchronizer alone =
        new ServerTreeSettingsSynchronizer(null, null, applied::add, () -> {}, () -> {}, () -> {});

    alone.applyInitialSettings();
    alone.bindListeners();
    alone.shutdown();

    assertEquals(List.of(ServerTreeDisplaySettings.DEFAULTS), applied);
  }

  /** Returns what happened since the last call, including work queued for the EDT. */
  private List<String> take() throws Exception {
    SwingUtilities.invokeAndWait(() -> {});
    List<String> taken = List.copyOf(events);
    events.clear();
    return taken;
  }
}

package cafe.woden.ircclient.ui.servertree.state;

import cafe.woden.ircclient.diagnostics.api.JfrRuntimeEventsPort;
import cafe.woden.ircclient.ui.servertree.view.ServerTreeDisplaySettings;
import cafe.woden.ircclient.ui.settings.UiSettings;
import cafe.woden.ircclient.ui.settings.UiSettingsBus;
import java.beans.PropertyChangeListener;
import java.util.Objects;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;

/** Keeps the server tree's display settings and Java Flight Recorder node up to date. */
public final class ServerTreeSettingsSynchronizer {

  private final UiSettingsBus settingsBus;
  private final JfrRuntimeEventsPort jfrRuntimeEventsService;
  private final Consumer<ServerTreeDisplaySettings> applyDisplaySettings;
  private final Runnable clearTypingIndicators;
  private final Runnable refreshTreeLayout;
  private final Runnable refreshJfrNode;

  private volatile ServerTreeDisplaySettings current = ServerTreeDisplaySettings.DEFAULTS;
  private Consumer<UiSettings> settingsListener;
  private Runnable badgeScaleListener;
  private PropertyChangeListener jfrStateListener;

  /**
   * @param settingsBus may be null, which keeps the defaults
   * @param jfrRuntimeEventsService may be null
   * @param applyDisplaySettings receives the settings whenever they are read
   * @param clearTypingIndicators runs when the user turns typing indicators off
   * @param refreshTreeLayout runs on the EDT after a settings change
   * @param refreshJfrNode runs on the EDT after flight recording is turned on or off
   */
  public ServerTreeSettingsSynchronizer(
      UiSettingsBus settingsBus,
      JfrRuntimeEventsPort jfrRuntimeEventsService,
      Consumer<ServerTreeDisplaySettings> applyDisplaySettings,
      Runnable clearTypingIndicators,
      Runnable refreshTreeLayout,
      Runnable refreshJfrNode) {
    this.settingsBus = settingsBus;
    this.jfrRuntimeEventsService = jfrRuntimeEventsService;
    this.applyDisplaySettings =
        Objects.requireNonNull(applyDisplaySettings, "applyDisplaySettings");
    this.clearTypingIndicators =
        Objects.requireNonNull(clearTypingIndicators, "clearTypingIndicators");
    this.refreshTreeLayout = Objects.requireNonNull(refreshTreeLayout, "refreshTreeLayout");
    this.refreshJfrNode = Objects.requireNonNull(refreshJfrNode, "refreshJfrNode");
  }

  public void applyInitialSettings() {
    applySettings();
  }

  public void bindListeners() {
    if (settingsBus != null) {
      settingsListener =
          settings -> {
            boolean showedTyping = current.typingIndicators();
            applySettings();
            if (showedTyping && !current.typingIndicators()) clearTypingIndicators.run();
            SwingUtilities.invokeLater(refreshTreeLayout);
          };
      settingsBus.addListener(settingsListener);
      badgeScaleListener =
          () -> {
            applySettings();
            SwingUtilities.invokeLater(refreshTreeLayout);
          };
      settingsBus.addServerTreeBadgeScaleListener(badgeScaleListener);
    }

    if (jfrRuntimeEventsService != null) {
      jfrStateListener =
          event -> {
            if (!JfrRuntimeEventsPort.PROP_STATE.equals(event.getPropertyName())) return;
            SwingUtilities.invokeLater(refreshJfrNode);
          };
      jfrRuntimeEventsService.addStateListener(jfrStateListener);
    }
  }

  public void shutdown() {
    if (settingsListener != null) {
      settingsBus.removeListener(settingsListener);
      settingsListener = null;
      settingsBus.removeServerTreeBadgeScaleListener(badgeScaleListener);
      badgeScaleListener = null;
    }
    if (jfrStateListener != null) {
      jfrRuntimeEventsService.removeStateListener(jfrStateListener);
      jfrStateListener = null;
    }
  }

  private void applySettings() {
    current = ServerTreeDisplaySettings.read(settingsBus);
    applyDisplaySettings.accept(current);
  }
}

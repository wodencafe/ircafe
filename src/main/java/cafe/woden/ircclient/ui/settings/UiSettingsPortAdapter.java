package cafe.woden.ircclient.ui.settings;

import cafe.woden.ircclient.app.api.UiSettingsPort;
import cafe.woden.ircclient.app.api.UiSettingsSnapshot;
import io.reactivex.rxjava3.disposables.Disposable;
import java.util.Objects;
import java.util.function.Consumer;
import org.jmolecules.architecture.hexagonal.SecondaryAdapter;
import org.jmolecules.architecture.layered.InterfaceLayer;
import org.springframework.stereotype.Component;

/** UI-side adapter that exposes UiSettingsBus through the app-owned settings port. */
@Component
@SecondaryAdapter
@InterfaceLayer
public class UiSettingsPortAdapter implements UiSettingsPort {

  private final UiSettingsBus bus;

  public UiSettingsPortAdapter(UiSettingsBus bus) {
    this.bus = Objects.requireNonNull(bus, "bus");
  }

  @Override
  public UiSettingsSnapshot get() {
    return snapshot(bus.get());
  }

  @Override
  public Disposable onChange(Consumer<? super UiSettingsSnapshot> listener) {
    Consumer<UiSettings> busListener = settings -> listener.accept(snapshot(settings));
    bus.addListener(busListener);
    return Disposable.fromRunnable(() -> bus.removeListener(busListener));
  }

  private static UiSettingsSnapshot snapshot(UiSettings settings) {
    if (settings == null) {
      return UiSettingsSnapshot.defaults();
    }
    return new UiSettingsSnapshot(
        settings.notificationRules(),
        settings.notificationRuleCooldownSeconds(),
        settings.monitorIsonFallbackPollIntervalSeconds(),
        settings.ctcpRequestsInActiveTargetEnabled(),
        settings.typingIndicatorsReceiveEnabled(),
        settings.typingIndicatorsTreeEnabled(),
        settings.typingIndicatorsUsersListEnabled(),
        settings.typingIndicatorsTranscriptEnabled());
  }
}

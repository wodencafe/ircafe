package cafe.woden.ircclient.ui.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cafe.woden.ircclient.app.api.UiSettingsSnapshot;
import io.reactivex.rxjava3.disposables.Disposable;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class UiSettingsPortAdapterTest {

  private final UiSettingsBus bus =
      UiSettingsTestFixtures.bus(UiSettingsTestFixtures.builder().chatFontSize(11).build());
  private final UiSettingsPortAdapter adapter = new UiSettingsPortAdapter(bus);

  @Test
  void passesOnEachNewSnapshotUntilDisposed() {
    bus.set(UiSettingsTestFixtures.builder().chatFontSize(12).build());
    List<UiSettingsSnapshot> seen = new ArrayList<>();
    Disposable subscription = adapter.onChange(seen::add);

    bus.set(UiSettingsTestFixtures.builder().chatFontSize(13).build());
    assertEquals(List.of(adapter.get()), seen);

    subscription.dispose();
    bus.set(UiSettingsTestFixtures.builder().chatFontSize(14).build());
    assertEquals(1, seen.size());
  }

  @Test
  void missingSettingsBecomeTheDefaults() {
    List<UiSettingsSnapshot> seen = new ArrayList<>();
    adapter.onChange(seen::add);

    bus.set(null);

    assertEquals(List.of(UiSettingsSnapshot.defaults()), seen);
    assertEquals(UiSettingsSnapshot.defaults(), adapter.get());
  }
}

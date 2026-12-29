package cafe.woden.ircclient.ui.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class PreferencesCommitSupportTest {

  @Test
  void savesAndAnnouncesANewBadgeSizeWhenNothingElseChanged() {
    UiSettings unchanged = UiSettingsTestFixtures.defaultSettings();
    UiSettingsBus bus = UiSettingsTestFixtures.bus(unchanged);
    List<Object> events = new ArrayList<>();
    bus.addListener(settings -> events.add("settings"));
    bus.addServerTreeBadgeScaleListener(() -> events.add(bus.serverTreeBadgeScalePercent()));

    PreferencesCommitSupport.CommitRequest request =
        mock(PreferencesCommitSupport.CommitRequest.class, RETURNS_DEEP_STUBS);
    when(request.settingsBus()).thenReturn(bus);
    when(request.snapshot().next()).thenReturn(unchanged);
    when(request.snapshot().chatBehavior().serverTreeUnreadBadgeScalePercent()).thenReturn(150);

    PreferencesCommitSupport.commit(request);

    assertEquals(List.of(150), events);
    verify(request.chatBehaviorRuntimeConfig()).rememberServerTreeUnreadBadgeScalePercent(150);
  }
}

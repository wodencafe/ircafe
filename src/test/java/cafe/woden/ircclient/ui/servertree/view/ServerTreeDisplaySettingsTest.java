package cafe.woden.ircclient.ui.servertree.view;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cafe.woden.ircclient.ui.settings.UiSettingsBus;
import cafe.woden.ircclient.ui.settings.UiSettingsTestFixtures;
import java.awt.Color;
import org.junit.jupiter.api.Test;

class ServerTreeDisplaySettingsTest {

  @Test
  void readsWhatTheUserChose() {
    UiSettingsBus bus =
        UiSettingsTestFixtures.bus(
            UiSettingsTestFixtures.builder()
                .typingIndicatorsTreeEnabled(false)
                .typingIndicatorsTreeStyle("glow-dot")
                .serverTreeNotificationBadgesEnabled(false)
                .serverTreeUnreadChannelColor("#112233")
                .serverTreeHighlightChannelColor("#aabbcc")
                .build());
    bus.setServerTreeBadgeScalePercent(125);

    assertEquals(
        new ServerTreeDisplaySettings(
            false,
            ServerTreeTypingIndicatorStyle.GLOW_DOT,
            false,
            125,
            new Color(0x112233),
            new Color(0xAABBCC)),
        ServerTreeDisplaySettings.read(bus));
  }

  @Test
  void usesTheDefaultsWithoutSettings() {
    assertEquals(ServerTreeDisplaySettings.DEFAULTS, ServerTreeDisplaySettings.read(null));
    assertEquals(
        ServerTreeDisplaySettings.DEFAULTS,
        ServerTreeDisplaySettings.read(
            UiSettingsTestFixtures.bus(UiSettingsTestFixtures.defaultSettings())));
  }

  @Test
  void keepsTheBadgeSizeUsable() {
    UiSettingsBus bus = UiSettingsTestFixtures.bus(UiSettingsTestFixtures.defaultSettings());

    bus.setServerTreeBadgeScalePercent(10);
    assertEquals(50, ServerTreeDisplaySettings.read(bus).badgeScalePercent());

    bus.setServerTreeBadgeScalePercent(900);
    assertEquals(150, ServerTreeDisplaySettings.read(bus).badgeScalePercent());
  }
}

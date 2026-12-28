package cafe.woden.ircclient.ui.servertree.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.config.api.UiSettingsRuntimeConfigPort;
import cafe.woden.ircclient.ui.settings.UiSettingsTestFixtures;
import java.awt.Color;
import org.junit.jupiter.api.Test;

class ServerTreeDisplaySettingsTest {

  private final UiSettingsRuntimeConfigPort runtimeConfig = mock(UiSettingsRuntimeConfigPort.class);

  @Test
  void readsWhatTheUserChose() {
    when(runtimeConfig.readServerTreeUnreadBadgeScalePercent(100)).thenReturn(125);

    assertEquals(
        new ServerTreeDisplaySettings(
            false,
            ServerTreeTypingIndicatorStyle.GLOW_DOT,
            false,
            125,
            new Color(0x112233),
            new Color(0xAABBCC)),
        ServerTreeDisplaySettings.read(
            UiSettingsTestFixtures.builder()
                .typingIndicatorsTreeEnabled(false)
                .typingIndicatorsTreeStyle("glow-dot")
                .serverTreeNotificationBadgesEnabled(false)
                .serverTreeUnreadChannelColor("#112233")
                .serverTreeHighlightChannelColor("#aabbcc")
                .build(),
            runtimeConfig));
  }

  @Test
  void usesTheDefaultsWithoutSettings() {
    assertEquals(ServerTreeDisplaySettings.DEFAULTS, ServerTreeDisplaySettings.read(null, null));
    assertEquals(
        ServerTreeDisplaySettings.DEFAULTS,
        ServerTreeDisplaySettings.read(UiSettingsTestFixtures.defaultSettings(), null));
  }

  @Test
  void keepsTheBadgeSizeUsable() {
    when(runtimeConfig.readServerTreeUnreadBadgeScalePercent(anyInt())).thenReturn(10, 900);
    assertEquals(50, ServerTreeDisplaySettings.read(null, runtimeConfig).badgeScalePercent());
    assertEquals(150, ServerTreeDisplaySettings.read(null, runtimeConfig).badgeScalePercent());

    when(runtimeConfig.readServerTreeUnreadBadgeScalePercent(anyInt()))
        .thenThrow(new IllegalStateException("unreadable"));
    assertEquals(100, ServerTreeDisplaySettings.read(null, runtimeConfig).badgeScalePercent());
  }
}

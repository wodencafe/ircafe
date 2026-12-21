package cafe.woden.ircclient.ui.settings.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.config.properties.UiProperties;
import org.junit.jupiter.api.Test;

class ThemeAccentSettingsTest {

  @Test
  void automaticIsTheDefaultAccentButNotAnExplicitChoice() {
    ThemeAccentSettings automatic = ThemeAccentSettings.automaticDefault();

    assertTrue(automatic.enabled());
    assertFalse(automatic.explicit());
    assertEquals(UiProperties.DEFAULT_ACCENT_COLOR, automatic.accentColor());
    assertEquals(UiProperties.DEFAULT_ACCENT_STRENGTH, automatic.strength());
    assertEquals(UiProperties.ACCENT_MODE_AUTOMATIC, automatic.mode());
  }

  @Test
  void theSameCobaltChosenOnPurposeIsADifferentSetting() {
    ThemeAccentSettings chosen =
        new ThemeAccentSettings(
            UiProperties.DEFAULT_ACCENT_COLOR, UiProperties.DEFAULT_ACCENT_STRENGTH);

    assertTrue(chosen.explicit());
    assertEquals(UiProperties.ACCENT_MODE_CUSTOM, chosen.mode());
    assertNotEquals(ThemeAccentSettings.automaticDefault(), chosen);
  }

  @Test
  void noColourMeansTheThemeAccent() {
    ThemeAccentSettings theme = new ThemeAccentSettings(null, 40);

    assertFalse(theme.enabled());
    assertFalse(theme.explicit());
    assertEquals(UiProperties.ACCENT_MODE_THEME, theme.mode());
  }

  @Test
  void busStartsFromTheConfiguredMode() {
    UiProperties automatic = mock(UiProperties.class);
    when(automatic.accentMode()).thenReturn(UiProperties.ACCENT_MODE_AUTOMATIC);
    when(automatic.accentColor()).thenReturn(UiProperties.DEFAULT_ACCENT_COLOR);
    when(automatic.accentStrength()).thenReturn(UiProperties.DEFAULT_ACCENT_STRENGTH);
    assertEquals(
        ThemeAccentSettings.automaticDefault(), new ThemeAccentSettingsBus(automatic).get());

    UiProperties custom = mock(UiProperties.class);
    when(custom.accentMode()).thenReturn(UiProperties.ACCENT_MODE_CUSTOM);
    when(custom.accentColor()).thenReturn(UiProperties.DEFAULT_ACCENT_COLOR);
    when(custom.accentStrength()).thenReturn(80);
    assertEquals(
        new ThemeAccentSettings(UiProperties.DEFAULT_ACCENT_COLOR, 80),
        new ThemeAccentSettingsBus(custom).get());
  }
}

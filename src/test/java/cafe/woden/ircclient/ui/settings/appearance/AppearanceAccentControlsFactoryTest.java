package cafe.woden.ircclient.ui.settings.appearance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cafe.woden.ircclient.config.properties.UiProperties;
import cafe.woden.ircclient.ui.settings.theme.ThemeAccentSettings;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class AppearanceAccentControlsFactoryTest {

  @Test
  void automaticAccentOpensAsAutomaticAndReadsBackUnchanged() throws Exception {
    AccentControls controls = build(ThemeAccentSettings.automaticDefault());

    assertEquals(AccentPreset.AUTOMATIC, controls.preset.getSelectedItem());
    assertFalse(controls.enabled.isSelected());
    assertTrue(controls.automaticSelected());
    assertEquals(ThemeAccentSettings.automaticDefault(), read(controls));
  }

  @Test
  void explicitCobaltOpensAsTheCobaltPreset() throws Exception {
    AccentControls controls =
        build(
            new ThemeAccentSettings(
                UiProperties.DEFAULT_ACCENT_COLOR, UiProperties.DEFAULT_ACCENT_STRENGTH));

    assertEquals(AccentPreset.IRCAFE_COBALT, controls.preset.getSelectedItem());
    assertTrue(controls.enabled.isSelected());
    assertFalse(controls.automaticSelected());
  }

  @Test
  void tickingTheOverrideBoxTurnsAutomaticIntoAnExplicitChoice() throws Exception {
    AccentControls controls = build(ThemeAccentSettings.automaticDefault());

    onEdt(controls.enabled::doClick);

    assertEquals(AccentPreset.IRCAFE_COBALT, controls.preset.getSelectedItem());
    ThemeAccentSettings settings = read(controls);
    assertTrue(settings.explicit());
    assertEquals(UiProperties.DEFAULT_ACCENT_COLOR, settings.accentColor());
  }

  @Test
  void presetsMoveBetweenAutomaticThemeAndColour() throws Exception {
    AccentControls controls = build(ThemeAccentSettings.automaticDefault());

    onEdt(() -> controls.preset.setSelectedItem(AccentPreset.VIOLET));
    assertTrue(controls.enabled.isSelected());
    assertEquals("#7C3AED", read(controls).accentColor());

    onEdt(() -> controls.preset.setSelectedItem(AccentPreset.THEME_DEFAULT));
    assertFalse(controls.enabled.isSelected());
    assertFalse(read(controls).enabled());
    assertFalse(read(controls).automatic());

    onEdt(() -> controls.preset.setSelectedItem(AccentPreset.AUTOMATIC));
    assertFalse(controls.enabled.isSelected());
    assertEquals(ThemeAccentSettings.automaticDefault(), read(controls));

    // Refreshing the controls must not quietly turn automatic into theme default.
    onEdt(controls.syncPresetFromHex);
    assertEquals(AccentPreset.AUTOMATIC, controls.preset.getSelectedItem());
  }

  @Test
  void theSwatchSitsInTheDropdownRowAndKeepsOneWidthForEveryPreset() throws Exception {
    AccentControls controls = build(ThemeAccentSettings.automaticDefault());

    assertSame(controls.preset.getParent(), controls.chip.getParent());
    assertTrue(SwingUtilities.isDescendingFrom(controls.chip, controls.panel));

    int width = controls.chip.getPreferredSize().width;
    for (AccentPreset preset : AccentPreset.values()) {
      // Choosing Custom from the list opens a colour picker; typing a colour gets there too.
      if (preset == AccentPreset.CUSTOM) {
        onEdt(() -> controls.hex.setText("#123456"));
      } else {
        onEdt(() -> controls.preset.setSelectedItem(preset));
      }
      assertEquals(preset, controls.preset.getSelectedItem());
      assertEquals(width, controls.chip.getPreferredSize().width, preset.name());
    }
  }

  @Test
  void untickingTheOverrideBoxMeansTheThemeAccent() throws Exception {
    AccentControls controls = build(new ThemeAccentSettings("#7C3AED", 80));

    onEdt(controls.enabled::doClick);

    assertEquals(AccentPreset.THEME_DEFAULT, controls.preset.getSelectedItem());
    assertFalse(read(controls).enabled());
  }

  private static AccentControls build(ThemeAccentSettings settings) throws Exception {
    AtomicReference<AccentControls> out = new AtomicReference<>();
    onEdt(() -> out.set(AppearanceAccentControlsFactory.build(settings)));
    return out.get();
  }

  private static ThemeAccentSettings read(AccentControls controls) throws Exception {
    return AppearanceControlsSupport.readAccentSettings(controls);
  }

  private static void onEdt(Runnable action) throws Exception {
    SwingUtilities.invokeAndWait(action);
  }
}

package cafe.woden.ircclient.ui.settings.spellcheck;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class SpellcheckSettingsBusTest {

  @Test
  void missingConfigurationUsesTheDefaults() {
    assertEquals(SpellcheckSettings.defaults(), new SpellcheckSettingsBus(null).get());
  }

  @Test
  void settingNullRestoresTheDefaults() {
    SpellcheckSettingsBus bus = new SpellcheckSettingsBus(null);

    bus.set(null);

    assertEquals(SpellcheckSettings.defaults(), bus.get());
  }
}

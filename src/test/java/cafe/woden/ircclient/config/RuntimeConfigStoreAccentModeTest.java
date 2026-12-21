package cafe.woden.ircclient.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cafe.woden.ircclient.config.properties.UiProperties;
import cafe.woden.ircclient.config.runtime.RuntimeConfigStore;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

class RuntimeConfigStoreAccentModeTest {

  @TempDir Path tempDir;

  @Test
  void explicitDefaultCobaltSurvivesARestart() {
    Path cfg = tempDir.resolve("ircafe.yml");
    RuntimeConfigStore store = RuntimeConfigStoreTestFixtures.store(cfg);

    store.rememberAccentMode(UiProperties.ACCENT_MODE_CUSTOM);
    store.rememberAccentColor(UiProperties.DEFAULT_ACCENT_COLOR);
    store.rememberAccentStrength(UiProperties.DEFAULT_ACCENT_STRENGTH);

    UiProperties props = reload(cfg);
    assertEquals(UiProperties.ACCENT_MODE_CUSTOM, props.accentMode());
    assertEquals(UiProperties.DEFAULT_ACCENT_COLOR, props.accentColor());
  }

  @Test
  void automaticSurvivesARestart() {
    Path cfg = tempDir.resolve("ircafe.yml");
    RuntimeConfigStore store = RuntimeConfigStoreTestFixtures.store(cfg);

    store.rememberAccentMode(UiProperties.ACCENT_MODE_AUTOMATIC);
    store.rememberAccentColor(UiProperties.DEFAULT_ACCENT_COLOR);
    store.rememberAccentStrength(UiProperties.DEFAULT_ACCENT_STRENGTH);

    assertEquals(UiProperties.ACCENT_MODE_AUTOMATIC, reload(cfg).accentMode());
  }

  @Test
  void themeAccentSurvivesARestart() {
    Path cfg = tempDir.resolve("ircafe.yml");
    RuntimeConfigStore store = RuntimeConfigStoreTestFixtures.store(cfg);

    store.rememberAccentMode(UiProperties.ACCENT_MODE_THEME);
    store.rememberAccentColor(null);
    store.rememberAccentStrength(40);

    UiProperties props = reload(cfg);
    assertEquals(UiProperties.ACCENT_MODE_THEME, props.accentMode());
    assertEquals(null, props.accentColor());
  }

  @Test
  void unknownModeIsNotWritten() throws Exception {
    Path cfg = tempDir.resolve("ircafe.yml");
    RuntimeConfigStore store = RuntimeConfigStoreTestFixtures.store(cfg);

    store.rememberAccentMode(UiProperties.ACCENT_MODE_CUSTOM);
    assertTrue(Files.readString(cfg).contains("accentMode"));

    store.rememberAccentMode("sometimes");
    assertFalse(Files.readString(cfg).contains("accentMode"));
  }

  private static UiProperties reload(Path cfg) {
    try (ConfigurableApplicationContext ctx =
        new SpringApplicationBuilder(UiPropertiesReloadTestConfig.class)
            .web(WebApplicationType.NONE)
            .properties("spring.config.import=optional:" + cfg.toUri())
            .run()) {
      return ctx.getBean(UiProperties.class);
    }
  }

  @Configuration(proxyBeanMethods = false)
  @EnableConfigurationProperties(UiProperties.class)
  static class UiPropertiesReloadTestConfig {}
}

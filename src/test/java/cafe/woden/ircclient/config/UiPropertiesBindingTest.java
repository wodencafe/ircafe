package cafe.woden.ircclient.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cafe.woden.ircclient.config.properties.UiProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class UiPropertiesBindingTest {

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner().withUserConfiguration(UiPropertiesTestConfig.class);

  @Test
  void defaultsLeaveOptionalMessageColorOverridesUnset() {
    runner.run(
        ctx -> {
          UiProperties props = ctx.getBean(UiProperties.class);
          assertNull(props.chatMessageColor());
          assertNull(props.chatNoticeColor());
          assertNull(props.chatActionColor());
          assertNull(props.chatErrorColor());
          assertNull(props.chatPresenceColor());
        });
  }

  @Test
  void messageColorOverridesNormalizeAndInvalidValuesClearToNull() {
    runner
        .withPropertyValues(
            "ircafe.ui.chatMessageColor=#aabbcc",
            "ircafe.ui.chatNoticeColor=0x223344",
            "ircafe.ui.chatActionColor=#334455",
            "ircafe.ui.chatErrorColor=#GG4455",
            "ircafe.ui.chatPresenceColor=   ")
        .run(
            ctx -> {
              UiProperties props = ctx.getBean(UiProperties.class);
              assertEquals("#AABBCC", props.chatMessageColor());
              assertEquals("#223344", props.chatNoticeColor());
              assertEquals("#334455", props.chatActionColor());
              assertNull(props.chatErrorColor());
              assertNull(props.chatPresenceColor());
            });
  }

  @Test
  void accentIsAutomaticUntilSomethingIsChosen() {
    runner.run(
        ctx -> {
          UiProperties props = ctx.getBean(UiProperties.class);
          assertEquals(UiProperties.ACCENT_MODE_AUTOMATIC, props.accentMode());
          assertEquals(UiProperties.DEFAULT_ACCENT_COLOR, props.accentColor());
          assertEquals(UiProperties.DEFAULT_ACCENT_STRENGTH, props.accentStrength());
        });
  }

  @Test
  void defaultCobaltWrittenByOlderBuildsStillCountsAsAutomatic() {
    runner
        .withPropertyValues("ircafe.ui.accentColor=#2d6bff", "ircafe.ui.accentStrength=100")
        .run(
            ctx ->
                assertEquals(
                    UiProperties.ACCENT_MODE_AUTOMATIC,
                    ctx.getBean(UiProperties.class).accentMode()));
  }

  @Test
  void cobaltChosenOnPurposeStaysCustom() {
    runner
        .withPropertyValues("ircafe.ui.accentMode=custom", "ircafe.ui.accentColor=#2D6BFF")
        .run(
            ctx -> {
              UiProperties props = ctx.getBean(UiProperties.class);
              assertEquals(UiProperties.ACCENT_MODE_CUSTOM, props.accentMode());
              assertEquals("#2D6BFF", props.accentColor());
            });
  }

  @Test
  void anyOtherColourOrStrengthIsAChoice() {
    runner
        .withPropertyValues("ircafe.ui.accentColor=#7c3aed")
        .run(
            ctx -> {
              UiProperties props = ctx.getBean(UiProperties.class);
              assertEquals(UiProperties.ACCENT_MODE_CUSTOM, props.accentMode());
              assertEquals("#7C3AED", props.accentColor());
            });
    runner
        .withPropertyValues("ircafe.ui.accentStrength=60")
        .run(
            ctx -> {
              UiProperties props = ctx.getBean(UiProperties.class);
              assertEquals(UiProperties.ACCENT_MODE_CUSTOM, props.accentMode());
              assertEquals(UiProperties.DEFAULT_ACCENT_COLOR, props.accentColor());
              assertEquals(60, props.accentStrength());
            });
    // A hand-edited colour outranks a stale "automatic" beside it.
    runner
        .withPropertyValues("ircafe.ui.accentMode=automatic", "ircafe.ui.accentColor=#FF5500")
        .run(
            ctx ->
                assertEquals(
                    UiProperties.ACCENT_MODE_CUSTOM, ctx.getBean(UiProperties.class).accentMode()));
  }

  @Test
  void blankColourOrThemeModeSwitchesTheOverrideOff() {
    runner
        .withPropertyValues("ircafe.ui.accentColor=")
        .run(
            ctx -> {
              UiProperties props = ctx.getBean(UiProperties.class);
              assertEquals(UiProperties.ACCENT_MODE_THEME, props.accentMode());
              assertNull(props.accentColor());
            });
    runner
        .withPropertyValues("ircafe.ui.accentMode=Theme", "ircafe.ui.accentColor=#FF5500")
        .run(
            ctx -> {
              UiProperties props = ctx.getBean(UiProperties.class);
              assertEquals(UiProperties.ACCENT_MODE_THEME, props.accentMode());
              assertNull(props.accentColor());
            });
  }

  @Test
  void memoryRefreshIntervalBindsFromConfig() {
    runner
        .withPropertyValues("ircafe.ui.memoryUsageRefreshIntervalMs=1500")
        .run(
            ctx -> {
              UiProperties props = ctx.getBean(UiProperties.class);
              assertEquals(1500, props.memoryUsageRefreshIntervalMs());
            });
  }

  @Test
  void dockLayoutPreserveDefaultsEnabled() {
    runner.run(
        ctx -> {
          UiProperties props = ctx.getBean(UiProperties.class);
          assertTrue(props.layout().preserveDockLayout());
        });
  }

  @Test
  void dockLayoutPreserveCanBeDisabledExplicitly() {
    runner
        .withPropertyValues("ircafe.ui.layout.preserveDockLayout=false")
        .run(
            ctx -> {
              UiProperties props = ctx.getBean(UiProperties.class);
              assertFalse(props.layout().preserveDockLayout());
            });
  }

  @Test
  void matrixUserListNameDisplayModeDefaultsToCompact() {
    runner.run(
        ctx -> {
          UiProperties props = ctx.getBean(UiProperties.class);
          assertEquals("compact", props.matrixUserListNameDisplayMode());
        });
  }

  @Test
  void matrixUserListNameDisplayModeNormalizesAliases() {
    runner
        .withPropertyValues("ircafe.ui.matrixUserListNameDisplayMode=display-name-and-user-id")
        .run(
            ctx -> {
              UiProperties props = ctx.getBean(UiProperties.class);
              assertEquals("verbose", props.matrixUserListNameDisplayMode());
            });
  }

  @Configuration(proxyBeanMethods = false)
  @EnableConfigurationProperties(UiProperties.class)
  static class UiPropertiesTestConfig {}
}

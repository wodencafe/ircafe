package cafe.woden.ircclient.ui.settings.theme;

import java.util.Objects;

/** Decides where the automatic accent yields to the theme. */
public final class ThemeAccentPolicy {
  private static final String NIMBUS_LAF_CLASS = "javax.swing.plaf.nimbus.NimbusLookAndFeel";

  private ThemeAccentPolicy() {}

  /**
   * Whether the installed theme has an accent that belongs to its palette.
   *
   * <p>The Nimbus variants are built around one hue each, so the app-wide IRCafe accent on top of
   * them reads as a second, unrelated colour. Themes without a palette of their own keep the IRCafe
   * accent.
   */
  public static boolean activeThemeKeepsOwnAccent() {
    return Objects.equals(NIMBUS_LAF_CLASS, ThemeLookAndFeelUtils.currentLookAndFeelClassName())
        && NimbusThemeOverrideService.variantActive();
  }
}

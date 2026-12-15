package cafe.woden.ircclient.ui.settings.theme;

import cafe.woden.ircclient.config.properties.UiProperties;
import cafe.woden.ircclient.ui.settings.SettingsColorSupport;
import cafe.woden.ircclient.ui.settings.SettingsRangeSupport;

/**
 * Optional theme accent override.
 *
 * <p>If {@link #accentColor()} is null, the theme's built-in accent is used. {@link #strength()}
 * blends between the theme's default accent and the chosen accent.
 *
 * <p>{@link #automatic()} is the out-of-the-box choice: the IRCafe accent, applied only to themes
 * that have no accent of their own. A colour the user picked is never automatic and applies to
 * every theme.
 */
public record ThemeAccentSettings(String accentColor, int strength, boolean automatic) {

  public ThemeAccentSettings {
    if (automatic) {
      accentColor = UiProperties.DEFAULT_ACCENT_COLOR;
      strength = UiProperties.DEFAULT_ACCENT_STRENGTH;
    }
    accentColor = normalizeHexOrNull(accentColor);
    strength = SettingsRangeSupport.normalizeThemePercent(strength);
  }

  /** An accent the user chose, or no override when {@code accentColor} is null. */
  public ThemeAccentSettings(String accentColor, int strength) {
    this(accentColor, strength, false);
  }

  /** The IRCafe accent, yielding to themes that bring their own. */
  public static ThemeAccentSettings automaticDefault() {
    return new ThemeAccentSettings(null, 0, true);
  }

  public boolean enabled() {
    return accentColor != null;
  }

  /** Whether the user picked this accent, as opposed to leaving the choice to the app. */
  public boolean explicit() {
    return enabled() && !automatic;
  }

  /** The persisted name of this choice: one of the {@code UiProperties.ACCENT_MODE_*} values. */
  public String mode() {
    if (automatic) return UiProperties.ACCENT_MODE_AUTOMATIC;
    return enabled() ? UiProperties.ACCENT_MODE_CUSTOM : UiProperties.ACCENT_MODE_THEME;
  }

  public static String normalizeHexOrNull(String raw) {
    return SettingsColorSupport.normalizeHexColorLenient(raw);
  }
}

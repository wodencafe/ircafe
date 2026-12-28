package cafe.woden.ircclient.ui.servertree.view;

import cafe.woden.ircclient.config.api.UiSettingsRuntimeConfigPort;
import cafe.woden.ircclient.ui.settings.UiSettings;
import java.awt.Color;
import java.util.Objects;

/**
 * How the server tree shows typing, badges and channel activity.
 *
 * @param unreadChannelColor color for channels with unread messages, or null for the theme's own
 * @param highlightChannelColor color for channels with highlights, or null for the theme's own
 */
public record ServerTreeDisplaySettings(
    boolean typingIndicators,
    ServerTreeTypingIndicatorStyle typingIndicatorStyle,
    boolean notificationBadges,
    int badgeScalePercent,
    Color unreadChannelColor,
    Color highlightChannelColor) {

  private static final int DEFAULT_BADGE_SCALE_PERCENT = 100;
  private static final int MIN_BADGE_SCALE_PERCENT = 50;
  private static final int MAX_BADGE_SCALE_PERCENT = 150;

  public static final ServerTreeDisplaySettings DEFAULTS =
      new ServerTreeDisplaySettings(
          true, ServerTreeTypingIndicatorStyle.DOTS, true, DEFAULT_BADGE_SCALE_PERCENT, null, null);

  public ServerTreeDisplaySettings {
    Objects.requireNonNull(typingIndicatorStyle, "typingIndicatorStyle");
    badgeScalePercent =
        Math.clamp(badgeScalePercent, MIN_BADGE_SCALE_PERCENT, MAX_BADGE_SCALE_PERCENT);
  }

  /** Reads the user's settings, using the defaults for a source that is missing. */
  public static ServerTreeDisplaySettings read(
      UiSettings settings, UiSettingsRuntimeConfigPort runtimeConfig) {
    int badgeScalePercent = readBadgeScalePercent(runtimeConfig);
    if (settings == null) {
      return new ServerTreeDisplaySettings(
          DEFAULTS.typingIndicators,
          DEFAULTS.typingIndicatorStyle,
          DEFAULTS.notificationBadges,
          badgeScalePercent,
          DEFAULTS.unreadChannelColor,
          DEFAULTS.highlightChannelColor);
    }
    return new ServerTreeDisplaySettings(
        settings.typingIndicatorsTreeEnabled(),
        ServerTreeTypingIndicatorStyle.from(settings.typingIndicatorsTreeStyle()),
        settings.serverTreeNotificationBadgesEnabled(),
        badgeScalePercent,
        parseColor(settings.serverTreeUnreadChannelColor()),
        parseColor(settings.serverTreeHighlightChannelColor()));
  }

  private static int readBadgeScalePercent(UiSettingsRuntimeConfigPort runtimeConfig) {
    if (runtimeConfig == null) return DEFAULT_BADGE_SCALE_PERCENT;
    try {
      return runtimeConfig.readServerTreeUnreadBadgeScalePercent(DEFAULT_BADGE_SCALE_PERCENT);
    } catch (RuntimeException e) {
      return DEFAULT_BADGE_SCALE_PERCENT;
    }
  }

  private static Color parseColor(String hex) {
    return hex == null ? null : Color.decode(hex);
  }
}

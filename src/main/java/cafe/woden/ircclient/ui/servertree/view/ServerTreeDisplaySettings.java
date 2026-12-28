package cafe.woden.ircclient.ui.servertree.view;

import cafe.woden.ircclient.ui.settings.UiSettings;
import cafe.woden.ircclient.ui.settings.UiSettingsBus;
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

  private static final int MIN_BADGE_SCALE_PERCENT = 50;
  private static final int MAX_BADGE_SCALE_PERCENT = 150;

  public static final ServerTreeDisplaySettings DEFAULTS =
      new ServerTreeDisplaySettings(
          true, ServerTreeTypingIndicatorStyle.DOTS, true, 100, null, null);

  public ServerTreeDisplaySettings {
    Objects.requireNonNull(typingIndicatorStyle, "typingIndicatorStyle");
    badgeScalePercent =
        Math.clamp(badgeScalePercent, MIN_BADGE_SCALE_PERCENT, MAX_BADGE_SCALE_PERCENT);
  }

  /** Reads the user's settings, using the defaults if there are none. */
  public static ServerTreeDisplaySettings read(UiSettingsBus settingsBus) {
    UiSettings settings = settingsBus == null ? null : settingsBus.get();
    if (settings == null) return DEFAULTS;
    return new ServerTreeDisplaySettings(
        settings.typingIndicatorsTreeEnabled(),
        ServerTreeTypingIndicatorStyle.from(settings.typingIndicatorsTreeStyle()),
        settings.serverTreeNotificationBadgesEnabled(),
        settingsBus.serverTreeBadgeScalePercent(),
        parseColor(settings.serverTreeUnreadChannelColor()),
        parseColor(settings.serverTreeHighlightChannelColor()));
  }

  private static Color parseColor(String hex) {
    return hex == null ? null : Color.decode(hex);
  }
}

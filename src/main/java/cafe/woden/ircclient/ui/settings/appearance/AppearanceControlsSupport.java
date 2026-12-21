package cafe.woden.ircclient.ui.settings.appearance;

import cafe.woden.ircclient.config.api.ChatAppearanceRuntimeConfigPort;
import cafe.woden.ircclient.config.api.DockLayoutRuntimeConfigPort;
import cafe.woden.ircclient.config.api.ServerTreeAppearanceRuntimeConfigPort;
import cafe.woden.ircclient.config.api.ThemeAppearanceRuntimeConfigPort;
import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.settings.PreferencesUiSupport;
import cafe.woden.ircclient.ui.settings.SettingsColorSupport;
import cafe.woden.ircclient.ui.settings.UiSettings;
import cafe.woden.ircclient.ui.settings.theme.ChatThemeSettings;
import cafe.woden.ircclient.ui.settings.theme.ThemeAccentSettings;
import cafe.woden.ircclient.ui.settings.theme.ThemeTweakSettings;
import java.awt.Color;
import java.util.List;
import java.util.Map;

public final class AppearanceControlsSupport {
  private static final UiMessages MESSAGES = UiMessages.bundledDefaults();

  private AppearanceControlsSupport() {}

  static ThemeControls buildThemeControls(UiSettings current, Map<String, String> themeLabelById) {
    return AppearanceThemeControlsFactory.build(current, themeLabelById);
  }

  static AccentControls buildAccentControls(ThemeAccentSettings current) {
    return AppearanceAccentControlsFactory.build(current);
  }

  static ChatThemeControls buildChatThemeControls(ChatThemeSettings current) {
    return AppearanceChatThemeControlsFactory.build(current);
  }

  static TweakControls buildTweakControls(
      ThemeTweakSettings current, List<AutoCloseable> closeables) {
    return AppearanceFontControlsFactory.buildTweakControls(current, closeables);
  }

  static FontControls buildFontControls(UiSettings current, List<AutoCloseable> closeables) {
    return AppearanceFontControlsFactory.buildFontControls(current, closeables);
  }

  static AppearanceServerTreeControls buildServerTreeControls(UiSettings current) {
    return AppearanceServerTreeControlsFactory.build(current);
  }

  static ColorField buildOptionalColorField(String initialHex, String pickerTitle) {
    return AppearanceColorFieldFactory.build(initialHex, pickerTitle);
  }

  static ThemeTweakSettings readTweakSettings(TweakControls controls) {
    DensityOption option =
        PreferencesUiSupport.selectedComboItem(controls.density, DensityOption.class, null);
    String densityId = option != null ? option.id : "auto";
    String uiFontFamily = PreferencesUiSupport.selectedComboText(controls.uiFontFamily);
    if (uiFontFamily.isBlank()) uiFontFamily = ThemeTweakSettings.DEFAULT_UI_FONT_FAMILY;
    return new ThemeTweakSettings(
        ThemeTweakSettings.ThemeDensity.from(densityId),
        controls.cornerRadius.getValue(),
        controls.uiFontOverrideEnabled.isSelected(),
        uiFontFamily,
        PreferencesUiSupport.spinnerInt(controls.uiFontSize));
  }

  static ThemeAccentSettings readAccentSettings(AccentControls controls)
      throws AppearanceSettingsException {
    if (controls.automaticSelected()) return ThemeAccentSettings.automaticDefault();

    String accentColor = null;
    if (controls.enabled.isSelected()) {
      Color parsed = SettingsColorSupport.parseHexColorLenient(controls.hex.getText());
      if (parsed == null) {
        throw new AppearanceSettingsException(
            MESSAGES.text("preferences.appearance.validation.accentColor.title"),
            MESSAGES.text("preferences.appearance.validation.accentColor.message"));
      }
      accentColor = SettingsColorSupport.toHex(parsed);
    }
    return new ThemeAccentSettings(accentColor, controls.strength.getValue());
  }

  static ChatThemeSettings readChatThemeSettings(ChatThemeControls controls)
      throws AppearanceSettingsException {
    ChatThemeSettings.Preset preset =
        PreferencesUiSupport.selectedComboItem(
            controls.preset, ChatThemeSettings.Preset.class, ChatThemeSettings.Preset.DEFAULT);
    try {
      return new ChatThemeSettings(
          preset,
          SettingsColorSupport.normalizeOptionalHexForApply(
              controls.timestamp.hex.getText(),
              MESSAGES.text("preferences.appearance.field.timestampColor")),
          SettingsColorSupport.normalizeOptionalHexForApply(
              controls.system.hex.getText(),
              MESSAGES.text("preferences.appearance.field.serverSystem")),
          SettingsColorSupport.normalizeOptionalHexForApply(
              controls.mention.hex.getText(),
              MESSAGES.text("preferences.appearance.field.mentionHighlight")),
          controls.mentionStrength.getValue(),
          SettingsColorSupport.normalizeOptionalHexForApply(
              controls.message.hex.getText(),
              MESSAGES.text("preferences.appearance.field.userMessages")),
          SettingsColorSupport.normalizeOptionalHexForApply(
              controls.notice.hex.getText(),
              MESSAGES.text("preferences.appearance.field.noticeMessages")),
          SettingsColorSupport.normalizeOptionalHexForApply(
              controls.action.hex.getText(),
              MESSAGES.text("preferences.appearance.field.actionMessages")),
          SettingsColorSupport.normalizeOptionalHexForApply(
              controls.error.hex.getText(),
              MESSAGES.text("preferences.appearance.field.errorMessages")),
          SettingsColorSupport.normalizeOptionalHexForApply(
              controls.presence.hex.getText(),
              MESSAGES.text("preferences.appearance.field.presenceMessages")));
    } catch (IllegalArgumentException ex) {
      throw new AppearanceSettingsException(
          MESSAGES.text("preferences.appearance.validation.chatMessageColor.title"),
          ex.getMessage());
    }
  }

  static ServerTreeAppearanceSettings readServerTreeSettings(AppearanceServerTreeControls controls)
      throws AppearanceSettingsException {
    return AppearanceServerTreeControlsFactory.read(controls);
  }

  public static void rememberTweakSettings(
      ThemeAppearanceRuntimeConfigPort runtimeConfig, ThemeTweakSettings settings) {
    runtimeConfig.rememberUiDensity(settings.densityId());
    runtimeConfig.rememberCornerRadius(settings.cornerRadius());
    runtimeConfig.rememberUiFontOverrideEnabled(settings.uiFontOverrideEnabled());
    runtimeConfig.rememberUiFontFamily(settings.uiFontFamily());
    runtimeConfig.rememberUiFontSize(settings.uiFontSize());
  }

  public static void rememberAccentSettings(
      ThemeAppearanceRuntimeConfigPort runtimeConfig, ThemeAccentSettings settings) {
    runtimeConfig.rememberAccentMode(settings.mode());
    runtimeConfig.rememberAccentColor(settings.accentColor());
    runtimeConfig.rememberAccentStrength(settings.strength());
  }

  public static void rememberChatThemeSettings(
      ChatAppearanceRuntimeConfigPort runtimeConfig, ChatThemeSettings settings) {
    runtimeConfig.rememberChatThemePreset(settings.preset().name());
    runtimeConfig.rememberChatTimestampColor(settings.timestampColor());
    runtimeConfig.rememberChatSystemColor(settings.systemColor());
    runtimeConfig.rememberChatMessageColor(settings.messageColor());
    runtimeConfig.rememberChatNoticeColor(settings.noticeColor());
    runtimeConfig.rememberChatActionColor(settings.actionColor());
    runtimeConfig.rememberChatErrorColor(settings.errorColor());
    runtimeConfig.rememberChatPresenceColor(settings.presenceColor());
    runtimeConfig.rememberChatMentionBgColor(settings.mentionBgColor());
    runtimeConfig.rememberChatMentionStrength(settings.mentionStrength());
  }

  public static void rememberServerTreeSettings(
      ServerTreeAppearanceRuntimeConfigPort serverTreeRuntimeConfig,
      DockLayoutRuntimeConfigPort dockLayoutRuntimeConfig,
      ServerTreeAppearanceSettings settings) {
    AppearanceServerTreeControlsFactory.remember(
        serverTreeRuntimeConfig, dockLayoutRuntimeConfig, settings);
  }

  public record ServerTreeAppearanceSettings(
      String unreadChannelColor,
      String highlightChannelColor,
      boolean preserveDockLayoutBetweenSessions) {}

  public static final class AppearanceSettingsException extends Exception {
    private final String title;

    AppearanceSettingsException(String title, String message) {
      super(message);
      this.title = title;
    }

    public String title() {
      return title;
    }
  }
}

package cafe.woden.ircclient.ui.settings.theme;

import cafe.woden.ircclient.config.properties.UiProperties;
import org.jmolecules.architecture.layered.InterfaceLayer;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

@Component
@InterfaceLayer
@Lazy
public class ChatThemeSettingsBus {

  private volatile ChatThemeSettings current;

  public ChatThemeSettingsBus(UiProperties props) {
    ChatThemeSettings.Preset preset =
        props != null
            ? ChatThemeSettings.Preset.from(props.chatThemePreset())
            : ChatThemeSettings.Preset.DEFAULT;

    String ts = props != null ? props.chatTimestampColor() : null;
    String sys = props != null ? props.chatSystemColor() : null;
    String mention = props != null ? props.chatMentionBgColor() : null;
    String msg = props != null ? props.chatMessageColor() : null;
    String notice = props != null ? props.chatNoticeColor() : null;
    String action = props != null ? props.chatActionColor() : null;
    String error = props != null ? props.chatErrorColor() : null;
    String presence = props != null ? props.chatPresenceColor() : null;

    int strength = 35;
    if (props != null && props.chatMentionStrength() != null) {
      strength = props.chatMentionStrength();
    }

    this.current =
        new ChatThemeSettings(
            preset, ts, sys, mention, strength, msg, notice, action, error, presence);
  }

  public ChatThemeSettings get() {
    return current;
  }

  public void set(ChatThemeSettings next) {
    this.current =
        next != null
            ? next
            : new ChatThemeSettings(
                ChatThemeSettings.Preset.DEFAULT,
                null,
                null,
                null,
                35,
                null,
                null,
                null,
                null,
                null);
  }
}

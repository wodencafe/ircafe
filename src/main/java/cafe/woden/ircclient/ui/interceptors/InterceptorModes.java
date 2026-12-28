package cafe.woden.ircclient.ui.interceptors;

import cafe.woden.ircclient.model.InterceptorRuleMode;
import cafe.woden.ircclient.ui.localization.UiMessages;
import javax.swing.JComboBox;

/** What the interceptor forms show and allow for each way of matching text. */
final class InterceptorModes {

  private static final UiMessages MESSAGES = UiMessages.bundledDefaults();

  private InterceptorModes() {}

  static String label(InterceptorRuleMode mode) {
    if (mode == null) return MESSAGES.text("interceptors.mode.like");
    return switch (mode) {
      case ALL -> MESSAGES.text("interceptors.mode.all");
      case NONE -> MESSAGES.text("interceptors.mode.none");
      case LIKE -> MESSAGES.text("interceptors.mode.like");
      case GLOB -> MESSAGES.text("interceptors.mode.glob");
      case REGEX -> MESSAGES.text("interceptors.mode.regex");
    };
  }

  static InterceptorRuleMode selected(
      JComboBox<InterceptorRuleMode> combo, InterceptorRuleMode fallback) {
    return combo.getSelectedItem() instanceof InterceptorRuleMode mode ? mode : fallback;
  }

  /** Returns whether a mode matches against a pattern, so its text field is worth editing. */
  static boolean usesPattern(InterceptorRuleMode mode) {
    return mode != InterceptorRuleMode.ALL && mode != InterceptorRuleMode.NONE;
  }
}

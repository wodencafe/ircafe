package cafe.woden.ircclient.ui.interceptors;

import cafe.woden.ircclient.app.api.InterceptorEventType;
import cafe.woden.ircclient.model.BuiltInSound;
import cafe.woden.ircclient.model.InterceptorRule;
import java.util.Comparator;
import java.util.List;

/** Picks a sound that suits an interceptor's rules while the user hasn't chosen one. */
final class InterceptorDefaultSound {

  private InterceptorDefaultSound() {}

  /**
   * Returns the chosen sound, unless it is the generic one and the rules suggest a better fit. With
   * several event types, the most specific one decides.
   */
  static BuiltInSound choose(BuiltInSound chosen, List<InterceptorRule> rules) {
    if (chosen != BuiltInSound.NOTIF_1) return chosen;
    return rules.stream()
        .filter(InterceptorRule::enabled)
        .flatMap(rule -> InterceptorEventType.parseCsv(rule.eventTypesCsv()).stream())
        .min(Comparator.comparingInt(InterceptorDefaultSound::rank))
        .map(InterceptorDefaultSound::soundFor)
        .orElse(chosen);
  }

  /** Returns how specific an event type is, with the most specific lowest. */
  private static int rank(InterceptorEventType eventType) {
    return switch (eventType) {
      case HIGHLIGHT -> 0;
      case PRIVATE_MESSAGE, PRIVATE_ACTION -> 1;
      case ERROR -> 2;
      case NOTICE -> 3;
      case INVITE -> 4;
      case KICK -> 5;
      case CTCP -> 6;
      case QUIT -> 7;
      case PART -> 8;
      case JOIN -> 9;
      case NICK -> 10;
      case TOPIC -> 11;
      case MODE -> 12;
      case SERVER -> 13;
      case MESSAGE, ACTION -> 14;
    };
  }

  private static BuiltInSound soundFor(InterceptorEventType eventType) {
    return switch (eventType) {
      case HIGHLIGHT -> BuiltInSound.YOU_HIGHLIGHTED_1;
      case PRIVATE_MESSAGE, PRIVATE_ACTION -> BuiltInSound.PM_RECEIVED_1;
      case NOTICE -> BuiltInSound.NOTICE_RECEIVED_1;
      case INVITE -> BuiltInSound.CHANNEL_INVITE_1;
      case KICK -> BuiltInSound.SOMEBODY_GOT_KICKED;
      case CTCP -> BuiltInSound.SOMEBODY_SENT_CTCP_1;
      case JOIN -> BuiltInSound.USER_JOINED;
      case PART -> BuiltInSound.USER_LEFT_CHANNEL;
      case QUIT -> BuiltInSound.USER_DISCONNECTED_SERVER;
      case NICK -> BuiltInSound.SOMEBODY_NICK_CHANGED;
      case TOPIC -> BuiltInSound.TOPIC_CHANGED_1;
      case MESSAGE, ACTION -> BuiltInSound.SOMEBODY_SAID_SOMETHING_1;
      case MODE -> BuiltInSound.UNKNOWN_EVENT_2;
      case SERVER -> BuiltInSound.UNKNOWN_EVENT_1;
      case ERROR -> BuiltInSound.UNKNOWN_EVENT_3;
    };
  }
}

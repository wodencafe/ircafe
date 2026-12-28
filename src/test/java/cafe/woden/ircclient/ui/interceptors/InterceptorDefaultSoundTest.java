package cafe.woden.ircclient.ui.interceptors;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cafe.woden.ircclient.model.BuiltInSound;
import cafe.woden.ircclient.model.InterceptorRule;
import cafe.woden.ircclient.model.InterceptorRuleMode;
import java.util.List;
import org.junit.jupiter.api.Test;

class InterceptorDefaultSoundTest {

  @Test
  void theMostSpecificEventDecides() {
    assertEquals(
        BuiltInSound.SOMEBODY_GOT_KICKED,
        InterceptorDefaultSound.choose(
            BuiltInSound.NOTIF_1, List.of(rule(true, "message,join"), rule(true, "kick,topic"))));
  }

  @Test
  void ignoresRulesThatAreOff() {
    assertEquals(
        BuiltInSound.USER_JOINED,
        InterceptorDefaultSound.choose(
            BuiltInSound.NOTIF_1, List.of(rule(false, "notice"), rule(true, "join"))));
    assertEquals(
        BuiltInSound.NOTIF_1,
        InterceptorDefaultSound.choose(BuiltInSound.NOTIF_1, List.of(rule(false, "notice"))));
  }

  @Test
  void keepsASoundTheUserChose() {
    assertEquals(
        BuiltInSound.TOPIC_CHANGED_1,
        InterceptorDefaultSound.choose(
            BuiltInSound.TOPIC_CHANGED_1, List.of(rule(true, "notice"))));
  }

  private static InterceptorRule rule(boolean enabled, String eventTypes) {
    return new InterceptorRule(
        enabled,
        "Rule",
        eventTypes,
        InterceptorRuleMode.LIKE,
        "",
        InterceptorRuleMode.LIKE,
        "",
        InterceptorRuleMode.GLOB,
        "");
  }
}

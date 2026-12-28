package cafe.woden.ircclient.ui.interceptors;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cafe.woden.ircclient.model.InterceptorRule;
import cafe.woden.ircclient.model.InterceptorRuleMode;
import java.util.List;
import org.junit.jupiter.api.Test;

class InterceptorRulesTableModelTest {

  private final InterceptorRulesTableModel model = new InterceptorRulesTableModel();

  @Test
  void namesTheEventsOfARule() {
    assertEquals("Any Message", events(""));
    assertEquals("Message, Private Message", events("privmsg,pm"));
    assertEquals("Private Action", events("Private  Action"));
    assertEquals("Join, custom", events("join; custom"));
  }

  @Test
  void summarizesHowARuleMatches() {
    model.setRows(
        List.of(
            new InterceptorRule(
                true,
                "Rule",
                "",
                InterceptorRuleMode.REGEX,
                "a|b",
                InterceptorRuleMode.ALL,
                "ignored",
                InterceptorRuleMode.GLOB,
                "")));

    assertEquals("Regex: a|b", model.getValueAt(0, 3));
    assertEquals("(any)", model.getValueAt(0, 4));
    assertEquals("(any)", model.getValueAt(0, 5));
  }

  private Object events(String csv) {
    model.setRows(
        List.of(
            new InterceptorRule(
                true,
                "Rule",
                csv,
                InterceptorRuleMode.LIKE,
                "",
                InterceptorRuleMode.ALL,
                "",
                InterceptorRuleMode.ALL,
                "")));
    return model.getValueAt(0, 2);
  }
}

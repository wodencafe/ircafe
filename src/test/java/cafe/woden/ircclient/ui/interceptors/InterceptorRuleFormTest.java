package cafe.woden.ircclient.ui.interceptors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cafe.woden.ircclient.app.api.InterceptorEventType;
import cafe.woden.ircclient.model.InterceptorRule;
import cafe.woden.ircclient.model.InterceptorRuleMode;
import com.formdev.flatlaf.FlatClientProperties;
import java.awt.Component;
import java.awt.Container;
import java.util.Arrays;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JTextField;
import org.junit.jupiter.api.Test;

class InterceptorRuleFormTest {

  @Test
  void newRuleUsesAnyForNickAndHostmask() {
    InterceptorRule rule = InterceptorRuleForm.newRule(2);

    assertEquals("Rule 2", rule.label());
    assertEquals(InterceptorRuleMode.ALL, rule.nickMode());
    assertEquals(InterceptorRuleMode.ALL, rule.hostmaskMode());
  }

  @Test
  void returnsAnUntouchedRuleUnchanged() {
    InterceptorRule rule =
        new InterceptorRule(
            false,
            "Mentions",
            "message,ctcp",
            InterceptorRuleMode.REGEX,
            "a|b",
            InterceptorRuleMode.GLOB,
            "al*",
            InterceptorRuleMode.LIKE,
            "example.org");

    assertEquals(rule, new InterceptorRuleForm(null, rule).rule());
  }

  @Test
  void messageControlsNeedTheMessageEventAndAPatternMode() {
    InterceptorRuleForm form = form("", InterceptorRuleMode.LIKE, "ping");
    JComboBox<?> mode = find(form, JComboBox.class, c -> true);
    JTextField pattern = field(form, "Message pattern");
    assertFalse(mode.isEnabled());
    assertFalse(pattern.isEnabled());

    box(form, "Any Message").doClick();
    box(form, "Message").doClick();
    assertTrue(mode.isEnabled());
    assertTrue(pattern.isEnabled());

    mode.setSelectedItem(InterceptorRuleMode.ALL);
    assertTrue(mode.isEnabled());
    assertFalse(pattern.isEnabled());
    assertEquals("", form.rule().messagePattern());
  }

  @Test
  void otherModesDoNotTurnOnTheMessagePattern() {
    InterceptorRuleForm form = form("", InterceptorRuleMode.LIKE, "");
    int[] position = {0};
    JComboBox<?> nickMode = find(form, JComboBox.class, c -> position[0]++ == 1);

    nickMode.setSelectedItem(InterceptorRuleMode.GLOB);

    assertTrue(field(form, "Nick pattern").isEnabled());
    assertFalse(field(form, "Message pattern").isEnabled());
  }

  @Test
  void dropsAMessagePatternThatNoChosenEventUses() {
    assertEquals("", form("join", InterceptorRuleMode.LIKE, "ping").rule().messagePattern());
    assertEquals("ping", form("ctcp", InterceptorRuleMode.LIKE, "ping").rule().messagePattern());
  }

  @Test
  void hasNoRuleWithoutEventTypes() {
    InterceptorRuleForm form = form("join", InterceptorRuleMode.LIKE, "");
    box(form, "Join").doClick();

    assertNull(form.rule());
  }

  @Test
  void listsEveryEventTypeWhenAllAreChosen() {
    String all =
        Arrays.stream(InterceptorEventType.values())
            .map(InterceptorEventType::token)
            .collect(Collectors.joining(","));

    assertEquals(all, form(all, InterceptorRuleMode.LIKE, "").rule().eventTypesCsv());
  }

  @Test
  void offersAnExistingPatternToTheCtcpHelper() {
    InterceptorRuleForm form = form("ctcp", InterceptorRuleMode.LIKE, "PING  1 2");

    assertEquals("PING", field(form, "CTCP command").getText());
    assertEquals("1 2", field(form, "Optional CTCP value").getText());
    assertEquals(
        "", field(form("ctcp", InterceptorRuleMode.REGEX, "PING"), "CTCP command").getText());
  }

  private static InterceptorRuleForm form(
      String events, InterceptorRuleMode messageMode, String messagePattern) {
    return new InterceptorRuleForm(
        null,
        new InterceptorRule(
            true,
            "Rule",
            events,
            messageMode,
            messagePattern,
            InterceptorRuleMode.ALL,
            "",
            InterceptorRuleMode.ALL,
            ""));
  }

  private static JCheckBox box(Container form, String text) {
    return find(form, JCheckBox.class, b -> text.equals(b.getText()));
  }

  private static JTextField field(Container form, String placeholder) {
    return find(
        form,
        JTextField.class,
        f -> placeholder.equals(f.getClientProperty(FlatClientProperties.PLACEHOLDER_TEXT)));
  }

  private static <T extends Component> T find(
      Container parent, Class<T> type, Predicate<T> matches) {
    T found = search(parent, type, matches);
    if (found == null) throw new AssertionError("No matching " + type.getSimpleName());
    return found;
  }

  private static <T extends Component> T search(
      Container parent, Class<T> type, Predicate<T> matches) {
    for (Component child : parent.getComponents()) {
      if (type.isInstance(child) && matches.test(type.cast(child))) return type.cast(child);
      if (child instanceof Container container) {
        T found = search(container, type, matches);
        if (found != null) return found;
      }
    }
    return null;
  }
}

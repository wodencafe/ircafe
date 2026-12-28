package cafe.woden.ircclient.ui.interceptors;

import cafe.woden.ircclient.app.api.InterceptorEventType;
import cafe.woden.ircclient.model.InterceptorRule;
import cafe.woden.ircclient.model.InterceptorRuleMode;
import cafe.woden.ircclient.ui.icons.SvgIcons;
import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.util.MigConstraints;
import cafe.woden.ircclient.ui.util.MigLayoutConstraints;
import cafe.woden.ircclient.ui.util.MigLayouts;
import com.formdev.flatlaf.FlatClientProperties;
import java.awt.Dimension;
import java.awt.Insets;
import java.awt.Window;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;

/** Edits one interceptor trigger rule. */
final class InterceptorRuleForm extends JPanel {

  static final String ANY_EVENT_KEY = "interceptors.rule.event.anyMessage";

  private static final UiMessages MESSAGES = UiMessages.bundledDefaults();

  private final Window owner;
  private final JCheckBox ruleEnabled;
  private final JTextField label;
  private final JCheckBox anyEvent;
  private final Map<InterceptorEventType, JCheckBox> events =
      new EnumMap<>(InterceptorEventType.class);
  private final JComboBox<InterceptorRuleMode> messageMode;
  private final JTextField messagePattern;
  private final JTextField ctcpCommand;
  private final JTextField ctcpValue;
  private final JButton applyCtcp = new JButton();
  private final JComboBox<InterceptorRuleMode> nickMode;
  private final JTextField nickPattern;
  private final JComboBox<InterceptorRuleMode> hostmaskMode;
  private final JTextField hostmaskPattern;

  /**
   * @param owner the window that messages about the input belong to, or null
   * @param seed the rule to start from
   */
  InterceptorRuleForm(Window owner, InterceptorRule seed) {
    super(
        MigLayouts.fillXWrapWithHideMode(
            10, 3, 3, "[right][pref!][grow,fill]", MigLayouts.rows(7, 6)));
    this.owner = owner;

    boolean anySeeded = seed.eventTypesCsv().isEmpty();
    ruleEnabled = new JCheckBox(message("interceptors.field.enabled"), seed.enabled());
    label = new JTextField(seed.label());
    anyEvent = new JCheckBox(message(ANY_EVENT_KEY), anySeeded);
    EnumSet<InterceptorEventType> seededEvents =
        InterceptorEventType.parseCsv(seed.eventTypesCsv());
    for (InterceptorEventType type : InterceptorEventType.values()) {
      JCheckBox box = new JCheckBox(type.toString(), !anySeeded && seededEvents.contains(type));
      box.setToolTipText(message("interceptors.rule.event.tooltip", box.getText()));
      events.put(type, box);
    }

    messageMode = modeCombo(seed.messageMode());
    messagePattern = field(seed.messagePattern(), "interceptors.rule.message.placeholder");
    // The CTCP helper writes "COMMAND value" patterns, so offer an existing one back in parts.
    String[] ctcp =
        seed.messageMode() == InterceptorRuleMode.LIKE
            ? seed.messagePattern().split(" ", 2)
            : new String[] {""};
    ctcpCommand = field(ctcp[0].trim(), "interceptors.rule.ctcpCommand.placeholder");
    ctcpValue =
        field(ctcp.length > 1 ? ctcp[1].trim() : "", "interceptors.rule.ctcpValue.placeholder");
    nickMode = modeCombo(seed.nickMode());
    nickPattern = field(seed.nickPattern(), "interceptors.rule.nick.placeholder");
    hostmaskMode = modeCombo(seed.hostmaskMode());
    hostmaskPattern = field(seed.hostmaskPattern(), "interceptors.rule.hostmask.placeholder");

    applyCtcp.setIcon(SvgIcons.action("check", 16));
    applyCtcp.setDisabledIcon(SvgIcons.actionDisabled("check", 16));
    applyCtcp.setMargin(new Insets(2, 6, 2, 6));
    applyCtcp.setToolTipText(message("interceptors.rule.ctcpHelper.apply.tooltip"));
    applyCtcp.setFocusable(false);

    buildLayout();

    messageMode.addActionListener(e -> refreshPatternFields());
    nickMode.addActionListener(e -> refreshPatternFields());
    hostmaskMode.addActionListener(e -> refreshPatternFields());
    anyEvent.addActionListener(e -> refreshEventControls());
    for (JCheckBox box : events.values()) {
      box.addActionListener(e -> refreshEventControls());
    }
    applyCtcp.addActionListener(e -> applyCtcpHelper());
    refreshPatternFields();
    refreshEventControls();
  }

  /** Returns a rule to start from when adding the given rule, counted from 1. */
  static InterceptorRule newRule(int number) {
    return new InterceptorRule(
        true,
        message("interceptors.rule.defaultLabel", Math.max(1, number)),
        "",
        InterceptorRuleMode.LIKE,
        "",
        InterceptorRuleMode.ALL,
        "",
        InterceptorRuleMode.ALL,
        "");
  }

  /** Asks the user to edit a rule. Returns null if they cancelled or chose no event types. */
  static InterceptorRule prompt(Window owner, String title, InterceptorRule seed) {
    InterceptorRuleForm form = new InterceptorRuleForm(owner, seed);
    int choice =
        JOptionPane.showConfirmDialog(
            owner, form, title, JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
    if (choice != JOptionPane.OK_OPTION) return null;

    InterceptorRule rule = form.rule();
    if (rule == null) {
      JOptionPane.showMessageDialog(
          owner,
          message("interceptors.rule.eventTypesRequired", message(ANY_EVENT_KEY)),
          message("interceptors.rule.eventTypesRequired.title"),
          JOptionPane.WARNING_MESSAGE);
    }
    return rule;
  }

  /** Returns the rule as entered, or null if no event types are chosen. */
  InterceptorRule rule() {
    String eventTypesCsv = "";
    if (!anyEvent.isSelected()) {
      // Keep every type listed even if all are chosen: "any" leaves out types like Highlight.
      eventTypesCsv =
          events.entrySet().stream()
              .filter(entry -> entry.getValue().isSelected())
              .map(entry -> entry.getKey().token())
              .collect(Collectors.joining(","));
      if (eventTypesCsv.isEmpty()) return null;
    }

    boolean usesMessage = isChosen(InterceptorEventType.MESSAGE);
    boolean usesCtcp = isChosen(InterceptorEventType.CTCP);
    return new InterceptorRule(
        ruleEnabled.isSelected(),
        label.getText(),
        eventTypesCsv,
        InterceptorModes.selected(messageMode, InterceptorRuleMode.LIKE),
        usesMessage || usesCtcp ? pattern(messageMode, messagePattern) : "",
        InterceptorModes.selected(nickMode, InterceptorRuleMode.LIKE),
        pattern(nickMode, nickPattern),
        InterceptorModes.selected(hostmaskMode, InterceptorRuleMode.GLOB),
        pattern(hostmaskMode, hostmaskPattern));
  }

  private void buildLayout() {
    add(ruleEnabled, MigConstraints.spanXWrap(3));

    add(new JLabel(message("interceptors.rule.field.label")));
    add(label, MigConstraints.span2GrowXPushXMinWidth0Wrap());

    JPanel eventsGrid =
        new JPanel(
            MigLayouts.fillXWrapWithHideMode(
                0, 2, 3, MigLayoutConstraints.GROW_FILL_PAIR, MigLayouts.rows(2, 2)));
    for (JCheckBox box : events.values()) {
      eventsGrid.add(box, MigConstraints.growX());
    }
    JScrollPane eventsScroll = new JScrollPane(eventsGrid);
    eventsScroll.setBorder(BorderFactory.createEmptyBorder());
    eventsScroll.setPreferredSize(new Dimension(340, 130));
    eventsScroll.getVerticalScrollBar().setUnitIncrement(14);

    JPanel eventsPanel =
        new JPanel(
            MigLayouts.fillXWrapWithHideMode(
                0, 1, 3, MigLayoutConstraints.GROW_FILL, MigLayouts.rows(2, 4)));
    eventsPanel.add(anyEvent, MigConstraints.growX());
    eventsPanel.add(eventsScroll, MigConstraints.growXPushXMinWidth0());
    add(new JLabel(message("interceptors.rule.field.events")));
    add(eventsPanel, MigConstraints.span2GrowXPushXMinWidth0Wrap());

    addPatternRow("interceptors.rule.field.message", messageMode, messagePattern);

    JPanel ctcpRow = new JPanel(MigLayouts.fillX("[grow,fill]8[grow,fill]8[]", "[]"));
    ctcpRow.add(ctcpCommand, MigConstraints.growXPushXMinWidth0());
    ctcpRow.add(ctcpValue, MigConstraints.growXPushXMinWidth0());
    ctcpRow.add(applyCtcp, MigConstraints.widthHeight(36, 28));
    add(new JLabel(message("interceptors.rule.field.ctcpHelper")));
    add(ctcpRow, MigConstraints.span2GrowXPushXMinWidth0Wrap());

    addPatternRow("interceptors.rule.field.nick", nickMode, nickPattern);
    addPatternRow("interceptors.rule.field.hostmask", hostmaskMode, hostmaskPattern);
  }

  private void addPatternRow(
      String labelKey, JComboBox<InterceptorRuleMode> mode, JTextField pattern) {
    add(new JLabel(message(labelKey)));
    add(mode, MigConstraints.width(110));
    add(pattern, MigConstraints.growXPushXMinWidth0Wrap());
  }

  private void refreshPatternFields() {
    setEditable(messagePattern, usesPattern(messageMode));
    setEditable(nickPattern, usesPattern(nickMode));
    setEditable(hostmaskPattern, usesPattern(hostmaskMode));
  }

  private void refreshEventControls() {
    for (JCheckBox box : events.values()) {
      box.setEnabled(!anyEvent.isSelected());
    }

    boolean message = isChosen(InterceptorEventType.MESSAGE);
    messageMode.setEnabled(message);
    setEditable(messagePattern, message && usesPattern(messageMode));

    boolean ctcp = isChosen(InterceptorEventType.CTCP);
    setEditable(ctcpCommand, ctcp);
    setEditable(ctcpValue, ctcp);
    applyCtcp.setEnabled(ctcp);
  }

  private void applyCtcpHelper() {
    String command = ctcpCommand.getText().trim();
    String value = ctcpValue.getText().trim();
    if (command.isEmpty()) {
      JOptionPane.showMessageDialog(
          owner,
          message("interceptors.rule.ctcpHelper.commandRequired"),
          message("interceptors.rule.ctcpHelper.title"),
          JOptionPane.WARNING_MESSAGE);
      return;
    }

    anyEvent.setSelected(false);
    events.forEach((type, box) -> box.setSelected(type == InterceptorEventType.CTCP));
    messageMode.setSelectedItem(InterceptorRuleMode.LIKE);
    String normalizedCommand = command.toUpperCase(Locale.ROOT);
    messagePattern.setText(value.isEmpty() ? normalizedCommand : normalizedCommand + " " + value);
    refreshEventControls();
  }

  private boolean isChosen(InterceptorEventType type) {
    return !anyEvent.isSelected() && events.get(type).isSelected();
  }

  private static boolean usesPattern(JComboBox<InterceptorRuleMode> mode) {
    return InterceptorModes.usesPattern(InterceptorModes.selected(mode, InterceptorRuleMode.LIKE));
  }

  private static String pattern(JComboBox<InterceptorRuleMode> mode, JTextField field) {
    return usesPattern(mode) ? field.getText() : "";
  }

  private static void setEditable(JTextField field, boolean editable) {
    field.setEnabled(editable);
    field.setEditable(editable);
  }

  private static JTextField field(String text, String placeholderKey) {
    JTextField field = new JTextField(text);
    field.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, message(placeholderKey));
    return field;
  }

  private static JComboBox<InterceptorRuleMode> modeCombo(InterceptorRuleMode selected) {
    JComboBox<InterceptorRuleMode> combo =
        new JComboBox<>(
            new InterceptorRuleMode[] {
              InterceptorRuleMode.ALL,
              InterceptorRuleMode.LIKE,
              InterceptorRuleMode.GLOB,
              InterceptorRuleMode.REGEX
            });
    InterceptorComboRenderer.install(
        combo,
        InterceptorRuleMode.class,
        mode ->
            mode == InterceptorRuleMode.ALL
                ? message("interceptors.rule.mode.any")
                : InterceptorModes.label(mode));
    combo.setSelectedItem(selected);
    return combo;
  }

  private static String message(String code, Object... args) {
    return MESSAGES.text(code, args);
  }
}

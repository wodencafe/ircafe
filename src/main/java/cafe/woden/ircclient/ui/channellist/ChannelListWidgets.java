package cafe.woden.ircclient.ui.channellist;

import cafe.woden.ircclient.ui.icons.SvgIcons;
import java.awt.Dimension;
import java.util.Objects;
import javax.swing.JButton;
import javax.swing.JTextArea;
import javax.swing.JTextField;

/** Small Swing helpers shared by the channel list panel and its channel details window. */
final class ChannelListWidgets {

  static final int ACTION_ICON_SIZE = 16;
  private static final Dimension ACTION_BUTTON_SIZE = new Dimension(28, 28);

  private ChannelListWidgets() {}

  static void configureActionButton(
      JButton button, String iconName, String tooltip, String accessibleName) {
    button.setText("");
    button.setIcon(SvgIcons.action(iconName, ACTION_ICON_SIZE));
    button.setDisabledIcon(SvgIcons.actionDisabled(iconName, ACTION_ICON_SIZE));
    button.setToolTipText(tooltip);
    button.setFocusable(false);
    button.setPreferredSize(ACTION_BUTTON_SIZE);
    button.getAccessibleContext().setAccessibleName(accessibleName);
  }

  static JTextArea readOnlyArea(String value, int rows) {
    JTextArea area = new JTextArea(Objects.toString(value, ""));
    area.setEditable(false);
    area.setLineWrap(true);
    area.setWrapStyleWord(true);
    area.setRows(Math.max(1, rows));
    area.setCaretPosition(0);
    return area;
  }

  static void setFieldText(JTextField field, String value) {
    if (field == null) return;
    String next = Objects.toString(value, "");
    if (!Objects.equals(field.getText(), next)) {
      field.setText(next);
    }
    field.setCaretPosition(0);
  }

  static void setAreaText(JTextArea area, String value) {
    if (area == null) return;
    String next = Objects.toString(value, "");
    if (!Objects.equals(area.getText(), next)) {
      area.setText(next);
    }
    area.setCaretPosition(0);
  }
}

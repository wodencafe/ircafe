package cafe.woden.ircclient.ui.interceptors;

import cafe.woden.ircclient.ui.util.UiColorKeys;
import java.awt.Color;
import java.awt.Component;
import java.util.function.Function;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.UIManager;

/** Labels a combo box's items and keeps its closed state in the theme's combo box colors. */
final class InterceptorComboRenderer<T> extends DefaultListCellRenderer {

  private final JComboBox<T> combo;
  private final Class<T> itemType;
  private final Function<T, String> label;

  private InterceptorComboRenderer(
      JComboBox<T> combo, Class<T> itemType, Function<T, String> label) {
    this.combo = combo;
    this.itemType = itemType;
    this.label = label;
  }

  static <T> void install(JComboBox<T> combo, Class<T> itemType, Function<T, String> label) {
    combo.setRenderer(new InterceptorComboRenderer<>(combo, itemType, label));
  }

  @Override
  public Component getListCellRendererComponent(
      JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
    super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
    if (itemType.isInstance(value)) {
      setText(label.apply(itemType.cast(value)));
    }
    setFont(combo.getFont());
    if (index < 0) applyClosedColors();
    return this;
  }

  private void applyClosedColors() {
    Color foreground =
        combo.isEnabled()
            ? firstUiColor(
                UiColorKeys.COMBO_BOX_FOREGROUND,
                UiColorKeys.TEXT_FIELD_FOREGROUND,
                UiColorKeys.LABEL_FOREGROUND)
            : firstUiColor(
                UiColorKeys.COMBO_BOX_DISABLED_TEXT,
                UiColorKeys.LABEL_DISABLED_FOREGROUND,
                UiColorKeys.LABEL_FOREGROUND);
    Color background =
        firstUiColor(
            UiColorKeys.COMBO_BOX_BACKGROUND,
            UiColorKeys.TEXT_FIELD_BACKGROUND,
            UiColorKeys.PANEL_BACKGROUND);
    if (foreground != null) setForeground(foreground);
    if (background != null) setBackground(background);
  }

  /** Returns the first of these colors that the theme defines, or null. */
  static Color firstUiColor(String... keys) {
    for (String key : keys) {
      Color color = UIManager.getColor(key);
      if (color != null) return color;
    }
    return null;
  }
}

package cafe.woden.ircclient.ui.settings.theme;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import javax.swing.JTable;

/**
 * Selection colour handed to Nimbus tables.
 *
 * <p>Synth's table renderers only paint a selection colour that is <em>not</em> a {@link
 * javax.swing.plaf.UIResource}; a UIResource is treated as "unset" and replaced by the plain cell
 * background, so selected rows look unselected. The price is that a look and feel never replaces a
 * non-UIResource colour on its own, so {@link #release(Component)} hands these back before the next
 * look and feel is applied to existing tables.
 */
final class NimbusTableSelectionColor extends Color {

  private NimbusTableSelectionColor(Color color) {
    super(color.getRGB(), true);
  }

  static NimbusTableSelectionColor of(Color color) {
    return color == null ? null : new NimbusTableSelectionColor(color);
  }

  /** Clears theme-owned table selection colours so the incoming look and feel installs its own. */
  static void release(Component component) {
    if (component instanceof JTable table) {
      if (table.getSelectionBackground() instanceof NimbusTableSelectionColor) {
        table.setSelectionBackground(null);
      }
      if (table.getSelectionForeground() instanceof NimbusTableSelectionColor) {
        table.setSelectionForeground(null);
      }
    }
    if (component instanceof Container container) {
      for (Component child : container.getComponents()) {
        release(child);
      }
    }
  }
}

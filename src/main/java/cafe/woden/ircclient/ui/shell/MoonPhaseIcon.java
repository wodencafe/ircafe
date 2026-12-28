package cafe.woden.ircclient.ui.shell;

import cafe.woden.ircclient.ui.util.UiColorKeys;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.Icon;

/** Shows heap use as a moon that fills up, or a warning sign when it is nearly full. */
final class MoonPhaseIcon implements Icon {

  enum MoonPhase {
    EMPTY,
    NEW,
    WAXING_CRESCENT,
    FIRST_QUARTER,
    WAXING_GIBBOUS,
    FULL,
    WARNING;

    static MoonPhase forUsage(double usageRatio, boolean nearMax) {
      if (nearMax) return MoonPhase.WARNING;
      if (usageRatio < 0.05d) return MoonPhase.EMPTY;
      if (usageRatio < 0.25d) return MoonPhase.NEW;
      if (usageRatio < 0.45d) return MoonPhase.WAXING_CRESCENT;
      if (usageRatio < 0.65d) return MoonPhase.FIRST_QUARTER;
      if (usageRatio < 0.90d) return MoonPhase.WAXING_GIBBOUS;
      return MoonPhase.FULL;
    }
  }

  private final MoonPhase phase;
  private final int size;

  MoonPhaseIcon(MoonPhase phase, int size) {
    this.phase = phase == null ? MoonPhase.EMPTY : phase;
    this.size = Math.max(10, size);
  }

  @Override
  public int getIconWidth() {
    return size;
  }

  @Override
  public int getIconHeight() {
    return size;
  }

  @Override
  public void paintIcon(Component c, Graphics g, int x, int y) {
    if (!(g instanceof Graphics2D g2)) return;
    Object aa = g2.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

    Color fg = javax.swing.UIManager.getColor(UiColorKeys.LABEL_FOREGROUND);
    Color bg = javax.swing.UIManager.getColor(UiColorKeys.PANEL_BACKGROUND);
    if (fg == null) fg = Color.WHITE;
    if (bg == null) bg = Color.BLACK;

    int d = size - 2;
    int ox = x + 1;
    int oy = y + 1;

    if (phase == MoonPhase.WARNING) {
      int[] xs = {ox + d / 2, ox + d, ox};
      int[] ys = {oy, oy + d, oy + d};
      g2.setColor(new Color(246, 186, 42));
      g2.fillPolygon(xs, ys, 3);
      g2.setColor(new Color(60, 44, 10));
      g2.drawPolygon(xs, ys, 3);
      g2.drawLine(ox + d / 2, oy + d / 3, ox + d / 2, oy + (d * 2 / 3));
      g2.fillOval(ox + d / 2 - 1, oy + (d * 3 / 4), 3, 3);
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
      return;
    }

    g2.setColor(fg);
    g2.drawOval(ox, oy, d, d);

    switch (phase) {
      case EMPTY -> {
        // Outline only.
      }
      case NEW -> {
        g2.fillOval(ox, oy, d, d);
      }
      case WAXING_CRESCENT -> {
        g2.fillOval(ox, oy, d, d);
        g2.setColor(bg);
        g2.fillOval(ox + (d / 3), oy, d, d);
      }
      case FIRST_QUARTER -> {
        g2.fillOval(ox, oy, d, d);
        g2.setColor(bg);
        g2.fillRect(ox, oy, d / 2, d + 1);
      }
      case WAXING_GIBBOUS -> {
        g2.fillOval(ox, oy, d, d);
        g2.setColor(bg);
        g2.fillOval(ox - (d / 5), oy, d / 2, d);
      }
      case FULL -> {
        g2.setColor(new Color(246, 246, 232));
        g2.fillOval(ox, oy, d, d);
        g2.setColor(fg);
        g2.drawOval(ox, oy, d, d);
      }
      default -> {}
    }
    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
  }
}

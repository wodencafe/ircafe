package cafe.woden.ircclient.ui.shell;

import cafe.woden.ircclient.ui.util.UiColorKeys;
import cafe.woden.ircclient.ui.util.UiFontKeys;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Stroke;
import java.awt.geom.Arc2D;
import javax.swing.JComponent;

/** Draws heap use as a dial. */
final class MemoryDialGauge extends JComponent {
  private int percentUsed = -1;
  private long usedBytes;
  private long maxBytes;

  MemoryDialGauge(String tooltipText) {
    setOpaque(false);
    setPreferredSize(new Dimension(176, 176));
    setMinimumSize(new Dimension(150, 150));
    setToolTipText(tooltipText);
  }

  void setSnapshot(MemorySnapshot snapshot) {
    if (snapshot == null) {
      percentUsed = -1;
      usedBytes = 0L;
      maxBytes = 0L;
      repaint();
      return;
    }
    usedBytes = snapshot.usedBytes();
    maxBytes = snapshot.maxBytes();
    percentUsed = snapshot.percentUsed();
    repaint();
  }

  @Override
  protected void paintComponent(Graphics g) {
    super.paintComponent(g);
    if (!(g instanceof Graphics2D g2)) return;

    Object oldAa = g2.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
    Stroke oldStroke = g2.getStroke();
    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

    int pad = 12;
    int size = Math.min(getWidth(), getHeight()) - (pad * 2);
    if (size <= 10) {
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, oldAa);
      return;
    }
    int x = (getWidth() - size) / 2;
    int y = (getHeight() - size) / 2;
    int strokeW = Math.max(10, size / 9);

    Color track = uiColor(UiColorKeys.PROGRESS_BAR_BACKGROUND, new Color(228, 228, 228));
    Color text = uiColor(UiColorKeys.LABEL_FOREGROUND, new Color(33, 33, 33));
    Color arcStart = new Color(38, 166, 91);
    Color arcEnd = new Color(220, 73, 56);

    g2.setStroke(new BasicStroke(strokeW, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g2.setColor(track);
    g2.draw(new Arc2D.Double(x, y, size, size, 225, -270, Arc2D.OPEN));

    if (percentUsed >= 0) {
      double extent = -270.0d * percentUsed / 100.0d;
      GradientPaint paint =
          new GradientPaint(
              (float) x, (float) (y + size), arcStart, (float) (x + size), (float) y, arcEnd);
      g2.setPaint(paint);
      g2.draw(new Arc2D.Double(x, y, size, size, 225, extent, Arc2D.OPEN));
    }

    java.awt.Font baseFont = getFont();
    if (baseFont == null) {
      baseFont = javax.swing.UIManager.getFont(UiFontKeys.LABEL_FONT);
    }
    if (baseFont == null) {
      baseFont = new java.awt.Font("Dialog", java.awt.Font.PLAIN, 12);
    }

    String pctLabel = percentUsed >= 0 ? percentUsed + "%" : "n/a";
    g2.setColor(text);
    g2.setFont(baseFont.deriveFont(java.awt.Font.BOLD, Math.max(18f, size * 0.18f)));
    FontMetrics pctMetrics = g2.getFontMetrics();
    int pctX = (getWidth() - pctMetrics.stringWidth(pctLabel)) / 2;
    int pctY = (getHeight() / 2) + (pctMetrics.getAscent() / 3);
    g2.drawString(pctLabel, pctX, pctY);

    String detailLabel =
        maxBytes > 0L
            ? MemorySnapshot.toMib(usedBytes) + " / " + MemorySnapshot.toMib(maxBytes)
            : MemorySnapshot.toMib(usedBytes);
    g2.setFont(baseFont.deriveFont(java.awt.Font.PLAIN, Math.max(11f, size * 0.075f)));
    FontMetrics detailMetrics = g2.getFontMetrics();
    int detailX = (getWidth() - detailMetrics.stringWidth(detailLabel)) / 2;
    int detailY = pctY + detailMetrics.getHeight() + 2;
    g2.drawString(detailLabel, detailX, detailY);

    g2.setStroke(oldStroke);
    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, oldAa);
  }

  private static Color uiColor(String key, Color fallback) {
    Color c = javax.swing.UIManager.getColor(key);
    return c != null ? c : fallback;
  }
}

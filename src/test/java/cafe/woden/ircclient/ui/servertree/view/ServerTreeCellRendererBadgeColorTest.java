package cafe.woden.ircclient.ui.servertree.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cafe.woden.ircclient.ui.settings.SettingsColorSupport;
import cafe.woden.ircclient.ui.util.UiColorKeys;
import java.awt.Color;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.junit.jupiter.api.Test;

class ServerTreeCellRendererBadgeColorTest {

  @Test
  void unreadBadgeWearsTheEffectiveAccent() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          Object previous = UIManager.get(UiColorKeys.EFFECTIVE_ACCENT_COLOR);
          try {
            Color amber = new Color(0xE0, 0xA0, 0x30);
            UIManager.put(UiColorKeys.EFFECTIVE_ACCENT_COLOR, amber);

            assertEquals(amber.getRGB(), ServerTreeCellRenderer.unreadBadgeBackground().getRGB());
          } finally {
            UIManager.put(UiColorKeys.EFFECTIVE_ACCENT_COLOR, previous);
          }
        });
  }

  @Test
  void badgeTextStaysReadableOnAnyAccent() {
    Color[] accents = {
      new Color(0x2D, 0x6B, 0xFF), // IRCafe cobalt
      new Color(0xE0, 0xA0, 0x30), // amber
      new Color(0x9B, 0x7B, 0xE0), // violet
      new Color(0x5F, 0xC9, 0x7A), // green
      new Color(0xF0, 0xF0, 0xF0),
      new Color(0x10, 0x10, 0x10),
      new Color(205, 54, 54) // the highlight badge
    };
    for (Color accent : accents) {
      Color text = ServerTreeCellRenderer.badgeForeground(accent);
      assertTrue(
          SettingsColorSupport.contrastRatio(text, accent) >= 3.5,
          "badge text on " + Integer.toHexString(accent.getRGB()));
    }
  }

  @Test
  void blueAndRedBadgesKeepWhiteText() {
    assertEquals(Color.WHITE, ServerTreeCellRenderer.badgeForeground(new Color(0x2D, 0x6B, 0xFF)));
    assertEquals(Color.WHITE, ServerTreeCellRenderer.badgeForeground(new Color(205, 54, 54)));
  }
}

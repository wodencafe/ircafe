package cafe.woden.ircclient.ui.settings.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.awt.Color;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.UIResource;
import org.junit.jupiter.api.Test;

class NimbusTableSelectionColorTest {

  @Test
  void selectionColourIsNotAUiResourceSoSynthTablesPaintIt() {
    Color color = NimbusTableSelectionColor.of(new ColorUIResource(0x5E421C));

    assertFalse(color instanceof UIResource);
    assertEquals(0x5E421C, color.getRGB() & 0xFFFFFF);
    assertNull(NimbusTableSelectionColor.of(null));
  }

  @Test
  void releaseHandsBackThemeOwnedColoursAndKeepsCustomOnes() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          JTable themed = new JTable(2, 2);
          themed.setSelectionBackground(NimbusTableSelectionColor.of(Color.ORANGE));
          themed.setSelectionForeground(NimbusTableSelectionColor.of(Color.WHITE));
          JTable custom = new JTable(2, 2);
          custom.setSelectionBackground(Color.MAGENTA);
          custom.setSelectionForeground(Color.CYAN);
          JPanel root = new JPanel();
          root.add(new JScrollPane(themed));
          root.add(new JScrollPane(custom));

          NimbusTableSelectionColor.release(root);

          assertNull(themed.getSelectionBackground());
          assertNull(themed.getSelectionForeground());
          assertEquals(Color.MAGENTA, custom.getSelectionBackground());
          assertEquals(Color.CYAN, custom.getSelectionForeground());
        });
  }
}

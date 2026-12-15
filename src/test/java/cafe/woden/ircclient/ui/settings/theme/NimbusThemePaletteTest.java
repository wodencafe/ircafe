package cafe.woden.ircclient.ui.settings.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.stream.Stream;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.Painter;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.plaf.synth.Region;
import javax.swing.plaf.synth.SynthConstants;
import javax.swing.plaf.synth.SynthContext;
import javax.swing.plaf.synth.SynthLookAndFeel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class NimbusThemePaletteTest {
  private final NimbusThemeOverrideService overrides = new NimbusThemeOverrideService();
  private final ThemeLookAndFeelInstaller installer =
      new ThemeLookAndFeelInstaller(new ThemePresetRegistry(), overrides);
  private final String originalLaf = UIManager.getLookAndFeel().getClass().getName();

  static Stream<String> variants() {
    return new NimbusThemeOverrideService().variantIds().stream().sorted();
  }

  @AfterEach
  void restoreDefaults() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          overrides.clearDarkOverrides();
          overrides.clearTintOverrides();
          try {
            UIManager.setLookAndFeel(originalLaf);
          } catch (Exception e) {
            throw new IllegalStateException(e);
          }
        });
  }

  /**
   * Listeners may build components while the look and feel is being swapped, and Nimbus caches the
   * colours it resolves at that moment. The variant must already be in Nimbus's own table by then.
   */
  @ParameterizedTest
  @MethodSource("variants")
  void variantIsInNimbusDefaultsBeforeLookAndFeelListenersRun(String theme) throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          java.util.List<String> disagreements = new java.util.ArrayList<>();
          java.util.concurrent.atomic.AtomicInteger checked =
              new java.util.concurrent.atomic.AtomicInteger();
          java.beans.PropertyChangeListener probe =
              event -> {
                if (!"lookAndFeel".equals(event.getPropertyName())) return;
                var lookAndFeelDefaults = UIManager.getLookAndFeelDefaults();
                for (String key : overrides.appliedOverrideKeys()) {
                  checked.incrementAndGet();
                  // Equal is enough: Nimbus merges the two tables by entry equality.
                  if (!java.util.Objects.equals(UIManager.get(key), lookAndFeelDefaults.get(key))) {
                    disagreements.add(key);
                  }
                }
              };
          UIManager.addPropertyChangeListener(probe);
          try {
            installer.install(theme);
          } finally {
            UIManager.removePropertyChangeListener(probe);
          }
          assertTrue(checked.get() > 100, "variant overrides must be recorded: " + checked.get());
          assertEquals(java.util.List.of(), disagreements, theme);
        });
  }

  @ParameterizedTest
  @MethodSource("variants")
  void clearingRemovesEveryKeyTheVariantSet(String theme) throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          installer.install(theme);
          java.util.Set<String> applied = overrides.appliedOverrideKeys();
          var lookAndFeelDefaults = UIManager.getLookAndFeelDefaults();
          overrides.clearDarkOverrides();
          overrides.clearTintOverrides();
          for (String key : applied) {
            // With the developer override gone, lookups fall through to the look and feel.
            assertEquals(
                lookAndFeelDefaults.get(key), UIManager.get(key), theme + " leaked " + key);
          }
        });
  }

  @ParameterizedTest
  @MethodSource("variants")
  void bodyAndSelectionTextRemainReadable(String theme) throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          installer.install(theme);
          JComboBox<String> combo = new JComboBox<>(new String[] {"Example"});
          assertDropdownArrowPointsDown(combo);
          var style = SynthLookAndFeel.getStyle(combo, Region.COMBO_BOX);
          var context = new SynthContext(combo, Region.COMBO_BOX, style, SynthConstants.ENABLED);
          BufferedImage rendered = new BufferedImage(100, 30, BufferedImage.TYPE_INT_RGB);
          var graphics = rendered.createGraphics();
          try {
            style.getPainter(context).paintComboBoxBackground(context, graphics, 0, 0, 100, 30);
          } finally {
            graphics.dispose();
          }
          BufferedImage expected = paintSurface("ComboBox[Enabled]");
          for (int y = 1; y < 29; y++) {
            assertEquals(
                expected.getRGB(50, y),
                rendered.getRGB(50, y),
                "Rendered dropdown must use the theme painter");
          }
          for (String component :
              new String[] {
                "TextField",
                "PasswordField",
                "FormattedTextField",
                "TextPane",
                "TextArea",
                "List",
                "Table"
              }) {
            assertContrast(
                component,
                UIManager.getColor(component + ".foreground"),
                UIManager.getColor(component + ".background"));
          }
          for (String component : new String[] {"List", "Table", "Tree", "TextComponent"}) {
            assertContrast(
                component + " selection",
                UIManager.getColor(component + ".selectionForeground"),
                UIManager.getColor(component + ".selectionBackground"));
          }
          assertPainterContrast(
              "TabbedPane:TabbedPaneTab[Selected]",
              "TabbedPane:TabbedPaneTab[Selected].textForeground");
          assertPainterContrast("ComboBox[Enabled+Selected]", "ComboBox.selectionForeground");
          assertPainterContrast("ComboBox[Enabled]", "ComboBox.foreground");
          assertPainterContrast("ComboBox[MouseOver]", "ComboBox.foreground");
        });
  }

  /**
   * Transcript colours (timestamps, nicks, notices, chips) are chosen against {@code
   * TextPane.background}. Nimbus paints a text pane from its own painter and ignores that key, so
   * the key has to name the colour that painter uses or the contrast maths is done against the
   * wrong surface.
   */
  @ParameterizedTest
  @MethodSource("variants")
  void theDeclaredTextPaneBackgroundIsTheColourNimbusPaints(String theme) throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          installer.install(theme);
          javax.swing.JTextPane pane = new javax.swing.JTextPane();
          pane.setSize(120, 60);
          BufferedImage image = new BufferedImage(120, 60, BufferedImage.TYPE_INT_RGB);
          java.awt.Graphics2D g = image.createGraphics();
          try {
            pane.paint(g);
          } finally {
            g.dispose();
          }

          Color painted = new Color(image.getRGB(100, 50));
          Color declared = UIManager.getColor("TextPane.background");
          assertEquals(
              new Color(declared.getRGB()),
              painted,
              theme + " declares " + declared + " but paints");
        });
  }

  @ParameterizedTest
  @MethodSource("variants")
  void switchingBackToPlainNimbusRestoresDefaults(String theme) throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          installer.install("nimbus");
          String[] keys = {
            "TextPane.background",
            "PasswordField[Disabled].backgroundPainter",
            "Spinner:Panel:\"Spinner.formattedTextField\"[Disabled].backgroundPainter",
            "Spinner:\"Spinner.nextButton\"[Enabled].foregroundPainter",
            "ScrollBar:ScrollBarThumb[Enabled].backgroundPainter",
            "TextField[Enabled].background",
            "List[Selected].textForeground",
            "TextComponent.background",
            "ComboBox.background",
            "TabbedPane:TabbedPaneTab[Selected].backgroundPainter",
            "ComboBox[Enabled].backgroundPainter",
            "TableHeader.background",
            "Component.borderColor",
            "Button[Enabled].backgroundPainter",
            "ToggleButton[Disabled+Selected].textForeground",
            "CheckBox[Selected].iconPainter",
            "RadioButton[Enabled].iconPainter",
            "ProgressBar[Enabled].foregroundPainter",
            "SplitPane:SplitPaneDivider[Enabled].backgroundPainter",
            "PopupMenu[Enabled].backgroundPainter",
            "PopupMenuSeparator[Enabled].backgroundPainter"
          };
          Object[] baseline = Stream.of(keys).map(UIManager::get).toArray();
          installer.install(theme);
          installer.install("nimbus");
          for (int i = 0; i < keys.length; i++) {
            Object restored = UIManager.get(keys[i]);
            if (baseline[i] instanceof Painter<?>) {
              assertEquals(baseline[i].getClass(), restored.getClass(), keys[i]);
            } else {
              assertEquals(baseline[i], restored, keys[i]);
            }
          }
        });
  }

  static Stream<String> darkVariants() {
    NimbusThemeOverrideService service = new NimbusThemeOverrideService();
    return service.variantIds().stream().filter(service::isDarkVariant).sorted();
  }

  static Stream<String> lightVariants() {
    NimbusThemeOverrideService service = new NimbusThemeOverrideService();
    return service.variantIds().stream().filter(id -> !service.isDarkVariant(id)).sorted();
  }

  /** Stock Nimbus artwork is light: bright check boxes and disabled buttons lighter than live. */
  @ParameterizedTest
  @MethodSource("darkVariants")
  void darkVariantsDrawWidgetsFromTheDarkPalette(String theme) throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          installer.install(theme);
          Color panel = UIManager.getColor("Panel.background");
          Color text = UIManager.getColor("text");

          double enabled = luminanceAtCentre("Button[Enabled].backgroundPainter", 80, 28);
          double disabled = luminanceAtCentre("Button[Disabled].backgroundPainter", 80, 28);
          assertTrue(
              disabled < enabled,
              () -> theme + " disabled button " + disabled + " must recede below " + enabled);

          Color box = colourAtCentre("CheckBox[Enabled].iconPainter", 18, 18);
          assertTrue(
              ThemeColorUtils.contrastRatio(box, panel) < 1.6,
              () -> theme + " unchecked box must sit in the panel, was " + box);
          // The fill also carries a light tick, which caps how far it can rise above the panel.
          Color checked = colourAt("CheckBox[Selected].iconPainter", 18, 18, 4, 4);
          assertTrue(
              ThemeColorUtils.contrastRatio(checked, panel) >= 2.0,
              () -> theme + " checked box must stand out from the panel, was " + checked);
          Color radio = colourAt("RadioButton[Selected].iconPainter", 18, 18, 9, 4);
          assertTrue(
              ThemeColorUtils.contrastRatio(radio, panel) >= 2.0,
              () -> theme + " selected radio must stand out from the panel, was " + radio);

          // Popup menus show their own background around every separator rule.
          Color popup = colourAtCentre("PopupMenu[Enabled].backgroundPainter", 120, 60);
          assertContrast(theme + " popup menu surface", text, popup);
          assertEquals(
              new Color(panel.getRGB()),
              colourAt("PopupMenuSeparator[Enabled].backgroundPainter", 120, 5, 60, 0),
              theme + " separator must paint its rule only");

          Color progress = colourAtCentre("ProgressBar[Enabled].foregroundPainter", 60, 19);
          assertContrast(theme + " progress text", text, progress);
          Color track = colourAtCentre("ProgressBar[Enabled].backgroundPainter", 60, 19);
          assertContrast(theme + " progress track text", text, track);
          assertContrast(
              theme + " disabled selected toggle",
              UIManager.getColor("ToggleButton[Disabled+Selected].textForeground"),
              colourAtCentre("ToggleButton[Disabled+Selected].backgroundPainter", 80, 28),
              3.0);
        });
  }

  /** The highlighted notification bell and colour swatches set their own button background. */
  @ParameterizedTest
  @MethodSource("darkVariants")
  @SuppressWarnings("unchecked")
  void darkVariantButtonsKeepAnApplicationBackground(String theme) throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          installer.install(theme);
          Painter<JComponent> painter =
              (Painter<JComponent>) UIManager.get("Button[Enabled].backgroundPainter");
          javax.swing.JButton button = new javax.swing.JButton();
          Color highlight = new Color(255, 223, 128);
          button.setBackground(highlight);
          BufferedImage image = new BufferedImage(40, 24, BufferedImage.TYPE_INT_RGB);
          var g = image.createGraphics();
          try {
            painter.paint(g, button, 40, 24);
          } finally {
            g.dispose();
          }
          Color painted = new Color(image.getRGB(20, 12));
          assertTrue(
              ThemeColorUtils.contrastRatio(painted, highlight) < 1.15,
              () -> theme + " painted " + painted + " instead of the button's own background");
        });
  }

  @ParameterizedTest
  @MethodSource("lightVariants")
  void lightVariantsKeepStockWidgetArtwork(String theme) throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          installer.install("nimbus");
          Object stockCheck = UIManager.get("CheckBox[Enabled].iconPainter");
          Object stockButton = UIManager.get("Button[Enabled].backgroundPainter");
          installer.install(theme);
          assertEquals(
              stockCheck.getClass(), UIManager.get("CheckBox[Enabled].iconPainter").getClass());
          assertEquals(
              stockButton.getClass(),
              UIManager.get("Button[Enabled].backgroundPainter").getClass());
        });
  }

  /** The stock bar is orange on every theme unless the variant hands Nimbus its own hue. */
  @ParameterizedTest
  @MethodSource("lightVariants")
  void lightVariantsDrawTheProgressBarInTheirOwnHue(String theme) throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          installer.install(theme);
          Color focus = UIManager.getColor("nimbusFocus");
          Color text = UIManager.getColor("text");
          Color fill = colourAtCentre("ProgressBar[Enabled].foregroundPainter", 60, 19);

          assertTrue(
              hueDistance(fill, focus) < 0.06,
              theme + " progress fill " + fill + " should share the hue of " + focus);
          assertContrast(theme + " progress label on the fill", text, fill, 4.5);
        });
  }

  private static double hueDistance(Color a, Color b) {
    float ha = Color.RGBtoHSB(a.getRed(), a.getGreen(), a.getBlue(), null)[0];
    float hb = Color.RGBtoHSB(b.getRed(), b.getGreen(), b.getBlue(), null)[0];
    double distance = Math.abs(ha - hb);
    return Math.min(distance, 1.0 - distance);
  }

  private static double luminanceAtCentre(String painterKey, int width, int height) {
    return ThemeColorUtils.relativeLuminance(colourAtCentre(painterKey, width, height));
  }

  private static Color colourAtCentre(String painterKey, int width, int height) {
    return colourAt(painterKey, width, height, width / 2, height / 2);
  }

  @SuppressWarnings("unchecked")
  private static Color colourAt(String painterKey, int width, int height, int x, int y) {
    Painter<JComponent> painter = (Painter<JComponent>) UIManager.get(painterKey);
    assertNotNull(painter, painterKey);
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    var g = image.createGraphics();
    try {
      g.setColor(UIManager.getColor("Panel.background"));
      g.fillRect(0, 0, width, height);
      painter.paint(g, new JPanel(), width, height);
    } finally {
      g.dispose();
    }
    return new Color(image.getRGB(x, y));
  }

  private static void assertDropdownArrowPointsDown(JComboBox<?> combo) {
    JComponent arrow = null;
    for (var child : combo.getComponents()) {
      if (child instanceof JComponent component
          && "ComboBox.arrowButton".equals(component.getName())) {
        arrow = component;
      }
    }
    assertNotNull(arrow);
    var style = SynthLookAndFeel.getStyle(arrow, Region.ARROW_BUTTON);
    var context = new SynthContext(arrow, Region.ARROW_BUTTON, style, SynthConstants.ENABLED);
    BufferedImage glyph = new BufferedImage(20, 20, BufferedImage.TYPE_INT_ARGB);
    var graphics = glyph.createGraphics();
    try {
      style
          .getPainter(context)
          .paintArrowButtonForeground(
              context, graphics, 0, 0, 20, 20, javax.swing.SwingConstants.SOUTH);
    } finally {
      graphics.dispose();
    }
    int upperPixels = 0;
    int lowerPixels = 0;
    for (int x = 0; x < 20; x++) {
      for (int y = 0; y < 20; y++) {
        if ((glyph.getRGB(x, y) >>> 24) != 0) {
          if (y < 10) upperPixels++;
          else lowerPixels++;
        }
      }
    }
    assertTrue(
        upperPixels > lowerPixels && lowerPixels > 0,
        "Dropdown glyph must point down after Nimbus rotates it");
  }

  private static void assertPainterContrast(String state, String foregroundKey) {
    BufferedImage image = paintSurface(state);
    for (int y = 1; y < image.getHeight() - 1; y++) {
      assertContrast(state, UIManager.getColor(foregroundKey), new Color(image.getRGB(50, y)));
    }
  }

  @SuppressWarnings("unchecked")
  private static BufferedImage paintSurface(String state) {
    Painter<JComponent> painter = (Painter<JComponent>) UIManager.get(state + ".backgroundPainter");
    assertNotNull(painter, state);
    BufferedImage image = new BufferedImage(100, 30, BufferedImage.TYPE_INT_RGB);
    var g = image.createGraphics();
    try {
      painter.paint(g, new JPanel(), image.getWidth(), image.getHeight());
    } finally {
      g.dispose();
    }
    return image;
  }

  private static void assertContrast(String label, Color foreground, Color background) {
    assertContrast(label, foreground, background, 4.5);
  }

  private static void assertContrast(
      String label, Color foreground, Color background, double minimum) {
    assertNotNull(foreground, label + " foreground");
    assertNotNull(background, label + " background");
    double ratio = ThemeColorUtils.contrastRatio(foreground, background);
    assertTrue(
        ratio >= minimum,
        () -> label + " contrast was " + ratio + " (" + foreground + " on " + background + ")");
  }
}

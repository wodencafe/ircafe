package cafe.woden.ircclient.ui.gallery;

import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JPopupMenu;
import javax.swing.JProgressBar;
import javax.swing.JRadioButton;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.JToggleButton;
import javax.swing.JToolTip;
import javax.swing.JTree;
import javax.swing.SpinnerNumberModel;
import javax.swing.UIManager;
import javax.swing.table.JTableHeader;

/**
 * Measures what a theme actually paints for stock widgets: the dominant surface colour of each
 * widget state and how strongly its text stands out from it.
 *
 * <p>Synth resolves colours per state from compiled styles, so the colour a component reports and
 * the colour it paints can disagree. Sampling pixels catches that; reading UIManager keys does not.
 */
final class ThemeGalleryAudit {
  /** One measured widget state. */
  record Sample(String name, boolean enabled, Color surface, Color ink, double contrast) {
    boolean lowContrast() {
      return contrast < (enabled ? 4.5 : 2.0);
    }

    String line() {
      return String.format(
          "%-30s surface=%s ink=%s contrast=%5.2f%s",
          name, hex(surface), hex(ink), contrast, lowContrast() ? "  <-- LOW" : "");
    }
  }

  /** A selected row that is not painted with the theme's selection colour. */
  record SelectionMismatch(String name, Color painted, Color expected) {
    String line() {
      return String.format(
          "%-30s painted=%s expected=%s  <-- SELECTION", name, hex(painted), hex(expected));
    }
  }

  record Report(List<Sample> samples, List<SelectionMismatch> selectionMismatches) {
    String text(String theme) {
      StringBuilder out = new StringBuilder("# ").append(theme).append('\n');
      for (Sample sample : samples) out.append(sample.line()).append('\n');
      for (SelectionMismatch mismatch : selectionMismatches) {
        out.append(mismatch.line()).append('\n');
      }
      return out.toString();
    }

    List<String> findings() {
      List<String> findings = new ArrayList<>();
      for (Sample sample : samples) {
        if (sample.lowContrast()) findings.add(sample.line());
      }
      for (SelectionMismatch mismatch : selectionMismatches) findings.add(mismatch.line());
      return findings;
    }
  }

  private static final int SELECTION_TOLERANCE = 10;

  private final List<Sample> samples = new ArrayList<>();
  private final List<SelectionMismatch> selectionMismatches = new ArrayList<>();

  private ThemeGalleryAudit() {}

  /** Must run on the EDT with the theme under test installed. */
  static Report run() {
    ThemeGalleryAudit audit = new ThemeGalleryAudit();
    audit.measureControls();
    audit.measureTextSurfaces();
    audit.measureCollections();
    audit.measureMenus();
    audit.measureTabs();
    return new Report(List.copyOf(audit.samples), List.copyOf(audit.selectionMismatches));
  }

  private void measureControls() {
    widget("Label", new JLabel("Sample text"));
    widget("Label[disabled]", disabled(new JLabel("Sample text")));
    widget("Button", new JButton("Sample text"));
    widget("Button[disabled]", disabled(new JButton("Sample text")));
    widget("ToggleButton", new JToggleButton("Sample text"));
    widget("ToggleButton[selected]", new JToggleButton("Sample text", true));
    widget("ToggleButton[sel+disabled]", disabled(new JToggleButton("Sample text", true)));
    // Skip the leading icon so only the caption is measured.
    textOf("CheckBox", new JCheckBox("Sample text", true));
    textOf("CheckBox[disabled]", disabled(new JCheckBox("Sample text", true)));
    textOf("RadioButton", new JRadioButton("Sample text", true));
    textOf("RadioButton[disabled]", disabled(new JRadioButton("Sample text", true)));

    JProgressBar progress = new JProgressBar(0, 100);
    progress.setValue(100);
    progress.setStringPainted(true);
    progress.setString("Sample text");
    widget("ProgressBar[filled]", progress);
    JProgressBar empty = new JProgressBar(0, 100);
    empty.setStringPainted(true);
    empty.setString("Sample text");
    widget("ProgressBar[empty]", empty);

    JToolTip tip = new JToolTip();
    tip.setTipText("Sample text");
    widget("ToolTip", tip);
  }

  private void measureTextSurfaces() {
    widget("TextField", new JTextField("Sample text", 12));
    widget("TextField[disabled]", disabled(new JTextField("Sample text", 12)));
    JTextField readOnly = new JTextField("Sample text", 12);
    readOnly.setEditable(false);
    widget("TextField[read-only]", readOnly);
    // Enough echo dots to outweigh the border: six small ones leave the frame as the "ink".
    widget("PasswordField", new JPasswordField("sample text!", 12));
    widget("FormattedTextField", new JFormattedTextField("Sample text"));
    widget("TextArea", new JTextArea("Sample text\nSample text", 2, 14));
    JTextPane pane = new JTextPane();
    pane.setText("Sample text\nSample text");
    widget("TextPane", pane);

    widget("ComboBox", new JComboBox<>(new String[] {"Sample text"}));
    widget("ComboBox[disabled]", disabled(new JComboBox<>(new String[] {"Sample text"})));
    JComboBox<String> editable = new JComboBox<>(new String[] {"Sample text"});
    editable.setEditable(true);
    widget("ComboBox[editable]", editable);
    widget("Spinner", new JSpinner(new SpinnerNumberModel(123456, 0, 999999, 1)));
    widget(
        "Spinner[disabled]", disabled(new JSpinner(new SpinnerNumberModel(123456, 0, 999999, 1))));
  }

  private void measureCollections() {
    Color selection = UIManager.getColor("nimbusSelectionBackground");

    JList<String> list = new JList<>(new String[] {"Sample text", "Sample text", "Sample text"});
    list.setSelectedIndex(1);
    BufferedImage listImage = paint(list, new Dimension(220, list.getPreferredSize().height));
    region("List row", true, listImage, list.getCellBounds(0, 0));
    selected("List row[selected]", listImage, list.getCellBounds(1, 1), selection);

    JTable table =
        new JTable(
            new Object[][] {{"Sample text"}, {"Sample text"}, {"Sample text"}, {"Sample text"}},
            new Object[] {"Sample text"});
    table.setRowSelectionInterval(2, 2);
    BufferedImage tableImage = paint(table, new Dimension(220, table.getPreferredSize().height));
    region("Table row", true, tableImage, table.getCellRect(0, 0, true));
    region("Table row[alternate]", true, tableImage, table.getCellRect(1, 0, true));
    selected("Table row[selected]", tableImage, table.getCellRect(2, 0, true), selection);
    JTableHeader header = table.getTableHeader();
    widget("Table header", header, new Dimension(220, header.getPreferredSize().height));

    JTree tree = new JTree();
    tree.setSelectionRow(2);
    BufferedImage treeImage = paint(tree, new Dimension(220, tree.getPreferredSize().height));
    region("Tree row", true, treeImage, tree.getRowBounds(1));
    selected("Tree row[selected]", treeImage, tree.getRowBounds(2), selection);
  }

  private void measureMenus() {
    JMenuBar bar = new JMenuBar();
    JMenu menu = new JMenu("Sample text");
    bar.add(menu);
    widget("MenuBar menu", bar);

    JMenuItem plain = new JMenuItem("Sample text");
    JMenuItem armed = new JMenuItem("Sample text");
    armed.setArmed(true);
    JMenuItem off = disabled(new JMenuItem("Sample text"));
    JCheckBoxMenuItem check = new JCheckBoxMenuItem("Sample text", true);
    JPopupMenu popup = new JPopupMenu();
    popup.add(plain);
    popup.add(armed);
    popup.add(off);
    popup.add(check);
    BufferedImage image = paint(popup, popup.getPreferredSize());
    region("MenuItem", true, image, plain.getBounds());
    region("MenuItem[armed]", true, image, armed.getBounds());
    region("MenuItem[disabled]", false, image, off.getBounds());
    region("CheckBoxMenuItem", true, image, textSide(check.getBounds()));
  }

  private void measureTabs() {
    JTabbedPane tabs = new JTabbedPane();
    tabs.addTab("Sample text", new JPanel());
    tabs.addTab("Sample text", new JPanel());
    tabs.addTab("Sample text", new JPanel());
    tabs.setEnabledAt(2, false);
    BufferedImage image = paint(tabs, new Dimension(420, 90));
    region("Tab[selected]", true, image, tabs.getBoundsAt(0));
    region("Tab", true, image, tabs.getBoundsAt(1));
    region("Tab[disabled]", false, image, tabs.getBoundsAt(2));
  }

  private void widget(String name, JComponent component) {
    widget(name, component, component.getPreferredSize());
  }

  private void widget(String name, JComponent component, Dimension size) {
    BufferedImage image = paint(component, size);
    region(name, component.isEnabled(), image, new Rectangle(0, 0, size.width, size.height));
  }

  private void textOf(String name, JComponent component) {
    Dimension size = component.getPreferredSize();
    BufferedImage image = paint(component, size);
    region(
        name, component.isEnabled(), image, textSide(new Rectangle(0, 0, size.width, size.height)));
  }

  private void selected(String name, BufferedImage image, Rectangle bounds, Color expected) {
    Sample sample = region(name, true, image, bounds);
    if (sample != null
        && expected != null
        && distance(sample.surface(), expected) > SELECTION_TOLERANCE) {
      selectionMismatches.add(new SelectionMismatch(name, sample.surface(), expected));
    }
  }

  private Sample region(String name, boolean enabled, BufferedImage image, Rectangle bounds) {
    if (bounds == null) return null;
    Rectangle area = bounds.intersection(new Rectangle(0, 0, image.getWidth(), image.getHeight()));
    if (area.isEmpty()) return null;

    Map<Integer, Integer> histogram = new HashMap<>();
    int[] pixels = image.getRGB(area.x, area.y, area.width, area.height, null, 0, area.width);
    for (int pixel : pixels) histogram.merge(pixel & 0xFFFFFF, 1, Integer::sum);
    int surfaceRgb =
        histogram.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey();
    Color surface = new Color(surfaceRgb);

    // Text covers only a few percent of a widget, so rank pixels by contrast and read the ink a
    // little below the top to ignore single stray pixels (focus dots, antialiasing fringes).
    double[] contrasts = new double[pixels.length];
    for (int i = 0; i < pixels.length; i++) {
      contrasts[i] = contrast(new Color(pixels[i] & 0xFFFFFF), surface);
    }
    double[] ranked = contrasts.clone();
    Arrays.sort(ranked);
    double inkContrast = ranked[Math.max(0, (int) (ranked.length * 0.985) - 1)];
    Color ink = surface;
    double best = Double.MAX_VALUE;
    for (int i = 0; i < pixels.length; i++) {
      double delta = Math.abs(contrasts[i] - inkContrast);
      if (delta < best) {
        best = delta;
        ink = new Color(pixels[i] & 0xFFFFFF);
      }
    }
    Sample sample = new Sample(name, enabled, surface, ink, inkContrast);
    samples.add(sample);
    return sample;
  }

  /** Paints a detached component over the panel colour, as it would sit in a dialog. */
  private static BufferedImage paint(JComponent component, Dimension size) {
    int width = Math.max(1, size.width);
    int height = Math.max(1, size.height);
    component.setSize(width, height);
    layoutTree(component);
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    Graphics2D graphics = image.createGraphics();
    try {
      Color panel = UIManager.getColor("Panel.background");
      graphics.setColor(panel != null ? new Color(panel.getRGB()) : Color.GRAY);
      graphics.fillRect(0, 0, width, height);
      // Not printAll: Swing hides table selection (and carets) while printing.
      component.paint(graphics);
    } finally {
      graphics.dispose();
    }
    return image;
  }

  private static void layoutTree(Component component) {
    component.doLayout();
    if (component instanceof java.awt.Container container) {
      for (Component child : container.getComponents()) layoutTree(child);
    }
  }

  /** Drops the leading icon column of check and radio style widgets. */
  private static Rectangle textSide(Rectangle bounds) {
    int skip = Math.min(bounds.width / 2, 26);
    return new Rectangle(bounds.x + skip, bounds.y, bounds.width - skip, bounds.height);
  }

  private static <T extends JComponent> T disabled(T component) {
    component.setEnabled(false);
    return component;
  }

  static double contrast(Color a, Color b) {
    double la = luminance(a);
    double lb = luminance(b);
    return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
  }

  private static double luminance(Color color) {
    return 0.2126 * channel(color.getRed())
        + 0.7152 * channel(color.getGreen())
        + 0.0722 * channel(color.getBlue());
  }

  private static double channel(int value) {
    double v = value / 255.0;
    return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
  }

  private static int distance(Color a, Color b) {
    return Math.max(
        Math.abs(a.getRed() - b.getRed()),
        Math.max(Math.abs(a.getGreen() - b.getGreen()), Math.abs(a.getBlue() - b.getBlue())));
  }

  private static String hex(Color color) {
    return color == null ? "(none)" : String.format("#%06X", color.getRGB() & 0xFFFFFF);
  }
}

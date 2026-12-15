package cafe.woden.ircclient.ui.gallery;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JProgressBar;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.JToolTip;
import javax.swing.JTree;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.UIManager;

/** Stock Swing widgets in their common states, used to eyeball a theme's base palette. */
final class ThemeGalleryWidgetPanel {

  private static final List<String> PALETTE_KEYS =
      List.of(
          "control",
          "text",
          "nimbusBase",
          "nimbusBlueGrey",
          "nimbusBorder",
          "nimbusLightBackground",
          "nimbusFocus",
          "nimbusSelectionBackground",
          "nimbusSelectedText",
          "nimbusDisabledText",
          "nimbusInfoBlue",
          "nimbusAlertYellow",
          "nimbusOrange",
          "nimbusRed",
          "nimbusGreen",
          "info",
          "Panel.background",
          "Label.foreground",
          "TextField.background",
          "TextField.foreground",
          "TextArea.background",
          "TextPane.background",
          "ComboBox.background",
          "Button.background",
          "List.background",
          "Table.background",
          "Table.gridColor",
          "TableHeader.background",
          "Tree.background",
          "Viewport.background",
          "MenuBar.background",
          "Menu.background",
          "MenuItem.background",
          "MenuItem.selectionBackground",
          "PopupMenu.background",
          "ToolTip.background",
          "TabbedPane.background",
          "SplitPane.background",
          "Separator.foreground",
          "Component.accentColor",
          "Component.linkColor",
          "Component.borderColor",
          "Component.warningColor",
          "Component.errorColor");

  private ThemeGalleryWidgetPanel() {}

  static JPanel buildWidgets() {
    JPanel root = new JPanel();
    root.setLayout(new BoxLayout(root, BoxLayout.Y_AXIS));
    root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

    JButton defaultButton = new JButton("Default");
    defaultButton.setDefaultCapable(true);
    root.add(
        row(
            "Buttons",
            new JButton("Enabled"),
            defaultButton,
            disabled(new JButton("Disabled")),
            new JToggleButton("Toggle off"),
            new JToggleButton("Toggle on", true),
            disabled(new JToggleButton("Toggle on, disabled", true))));

    ButtonGroup radios = new ButtonGroup();
    JRadioButton radioOff = new JRadioButton("Radio off");
    JRadioButton radioOn = new JRadioButton("Radio on", true);
    radios.add(radioOff);
    radios.add(radioOn);
    root.add(
        row(
            "Checks",
            new JCheckBox("Unchecked"),
            new JCheckBox("Checked", true),
            disabled(new JCheckBox("Disabled")),
            disabled(new JCheckBox("Disabled checked", true)),
            radioOff,
            radioOn,
            disabled(new JRadioButton("Radio disabled", true))));

    JTextField readOnly = new JTextField("Read-only field", 12);
    readOnly.setEditable(false);
    JTextField selected = new JTextField("Selected text", 10);
    selected.selectAll();
    selected.getCaret().setSelectionVisible(true);
    root.add(
        row(
            "Fields",
            new JTextField("Text field", 10),
            selected,
            readOnly,
            disabled(new JTextField("Disabled field", 10)),
            new JPasswordField("secret", 8),
            new JFormattedTextField(Integer.valueOf(12345))));

    JComboBox<String> editableCombo = new JComboBox<>(new String[] {"Editable combo", "Two"});
    editableCombo.setEditable(true);
    root.add(
        row(
            "Choosers",
            new JComboBox<>(new String[] {"Combo box", "Second", "Third"}),
            editableCombo,
            disabled(new JComboBox<>(new String[] {"Disabled combo"})),
            new JSpinner(new SpinnerNumberModel(42, 0, 100, 1)),
            disabled(new JSpinner(new SpinnerNumberModel(7, 0, 100, 1)))));

    JProgressBar progress = new JProgressBar(0, 100);
    progress.setValue(62);
    progress.setStringPainted(true);
    JProgressBar plainProgress = new JProgressBar(0, 100);
    plainProgress.setValue(35);
    JSlider slider = new JSlider(0, 100, 40);
    slider.setMajorTickSpacing(25);
    slider.setPaintTicks(true);
    slider.setPaintLabels(true);
    root.add(row("Ranges", slider, disabled(new JSlider(0, 100, 70)), progress, plainProgress));

    JLabel link = new JLabel("Link colour");
    link.setForeground(colorOr("Component.linkColor", link.getForeground()));
    JLabel warning = new JLabel("Warning colour");
    warning.setForeground(colorOr("Component.warningColor", warning.getForeground()));
    JLabel error = new JLabel("Error colour");
    error.setForeground(colorOr("Component.errorColor", error.getForeground()));
    JToolTip tip = new JToolTip();
    tip.setTipText("Tooltip text");
    root.add(
        row(
            "Labels",
            new JLabel("Label"),
            disabled(new JLabel("Disabled")),
            link,
            warning,
            error,
            tip));

    JToolBar toolBar = new JToolBar();
    toolBar.setFloatable(false);
    toolBar.add(new JButton("Tool"));
    toolBar.add(new JToggleButton("Pinned", true));
    toolBar.addSeparator();
    toolBar.add(disabled(new JButton("Off")));
    JSeparator separator = new JSeparator(SwingConstants.HORIZONTAL);
    separator.setPreferredSize(new Dimension(160, 4));
    root.add(row("Bars", toolBar, separator));

    root.add(Box.createVerticalStrut(8));
    root.add(buildCollections());
    root.add(Box.createVerticalStrut(8));
    root.add(buildContainers());
    return root;
  }

  static JPanel buildPalette() {
    JPanel grid = new JPanel(new GridLayout(0, 4, 6, 6));
    grid.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
    for (String key : PALETTE_KEYS) {
      Color color = UIManager.getColor(key);
      JLabel swatch = new JLabel();
      swatch.setOpaque(true);
      swatch.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
      swatch.setPreferredSize(new Dimension(250, 40));
      if (color == null) {
        swatch.setText(key + "  (unset)");
      } else {
        // Copy to a plain Color so Nimbus cannot substitute its own derived value.
        Color plain = new Color(color.getRGB(), true);
        swatch.setBackground(plain);
        swatch.setForeground(luminance(plain) > 0.45 ? Color.BLACK : Color.WHITE);
        swatch.setText(String.format("%s  #%06X", key, plain.getRGB() & 0xFFFFFF));
      }
      grid.add(swatch);
    }
    return grid;
  }

  private static JPanel buildCollections() {
    JList<String> list =
        new JList<>(new String[] {"alice", "bob", "carol", "dave", "erin", "frank", "grace"});
    list.setSelectedIndex(2);

    JTable table =
        new JTable(
            new Object[][] {
              {"#ircafe", "142", "IRCafe development"},
              {"#java", "1873", "Java, the language"},
              {"#linux", "2210", "Linux help"},
              {"#swing", "38", "Swing and AWT"}
            },
            new Object[] {"Channel", "Users", "Topic"});
    table.setRowSelectionInterval(1, 1);

    JTree tree = new JTree();
    tree.setSelectionRow(1);

    JTextArea area =
        new JTextArea(
            "Text area\nSecond line of plain text\nThird line, long enough to need scrolling "
                + "horizontally when the area is narrow\nFourth\nFifth\nSixth\nSeventh\nEighth");
    area.setRows(6);

    JPanel panel = new JPanel(new GridLayout(1, 4, 8, 0));
    panel.add(titled("List", new JScrollPane(list)));
    panel.add(titled("Table", new JScrollPane(table)));
    panel.add(titled("Tree", new JScrollPane(tree)));
    panel.add(titled("Text area", new JScrollPane(area)));
    panel.setPreferredSize(new Dimension(1000, 190));
    panel.setAlignmentX(Component.LEFT_ALIGNMENT);
    return panel;
  }

  private static JPanel buildContainers() {
    JTabbedPane tabs = new JTabbedPane();
    tabs.addTab("Selected", padded(new JLabel("Tab content")));
    tabs.addTab("Other", new JPanel());
    tabs.addTab("Disabled", new JPanel());
    tabs.setEnabledAt(2, false);

    JSplitPane split =
        new JSplitPane(
            JSplitPane.HORIZONTAL_SPLIT,
            padded(new JLabel("Left pane")),
            padded(new JLabel("Right pane")));
    split.setDividerLocation(140);

    JPanel panel = new JPanel(new GridLayout(1, 2, 8, 0));
    panel.add(titled("Tabbed pane", tabs));
    panel.add(titled("Split pane", split));
    panel.setPreferredSize(new Dimension(1000, 130));
    panel.setAlignmentX(Component.LEFT_ALIGNMENT);
    return panel;
  }

  private static JPanel row(String title, JComponent... components) {
    JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
    JLabel caption = new JLabel(title);
    caption.setPreferredSize(new Dimension(70, caption.getPreferredSize().height));
    row.add(caption);
    for (JComponent component : components) {
      row.add(component);
    }
    row.setAlignmentX(Component.LEFT_ALIGNMENT);
    return row;
  }

  private static JPanel titled(String title, JComponent content) {
    JPanel panel = new JPanel(new BorderLayout());
    panel.setBorder(BorderFactory.createTitledBorder(title));
    panel.add(content, BorderLayout.CENTER);
    return panel;
  }

  private static JPanel padded(JComponent content) {
    JPanel panel = new JPanel(new BorderLayout());
    panel.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
    panel.add(content, BorderLayout.CENTER);
    return panel;
  }

  private static <T extends JComponent> T disabled(T component) {
    component.setEnabled(false);
    return component;
  }

  private static Color colorOr(String key, Color fallback) {
    Color color = UIManager.getColor(key);
    // Synth replaces UIResource foregrounds with the style's own, so hand it a plain colour.
    return color != null ? new Color(color.getRGB(), true) : fallback;
  }

  private static double luminance(Color c) {
    return (0.2126 * c.getRed() + 0.7152 * c.getGreen() + 0.0722 * c.getBlue()) / 255.0;
  }
}

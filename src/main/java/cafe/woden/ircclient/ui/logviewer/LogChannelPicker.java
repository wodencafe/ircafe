package cafe.woden.ircclient.ui.logviewer;

import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.util.MigConstraints;
import cafe.woden.ircclient.ui.util.MigLayoutConstraints;
import cafe.woden.ircclient.ui.util.MigLayouts;
import com.formdev.flatlaf.FlatClientProperties;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** Popup in which the user ticks the channels to search. Changes apply as they are made. */
final class LogChannelPicker {

  private static final UiMessages MESSAGES = UiMessages.bundledDefaults();

  private final Component invoker;
  private final Consumer<List<String>> onChange;
  private final Runnable onCleared;

  private final JPopupMenu popup = new JPopupMenu();
  private final JTextField filterField = new JTextField();
  private final JLabel summary = new JLabel(" ");
  private final DefaultListModel<LogChannelOption> model = new DefaultListModel<>();
  private final JList<LogChannelOption> list = new JList<>(model);

  private final Set<String> selectedKeys = new LinkedHashSet<>();
  private List<LogChannelOption> options = List.of();

  /**
   * @param invoker the popup opens below it
   * @param onChange receives the ticked channels in name order, or none when any channel will do
   * @param onCleared runs after the user clears every tick at once
   */
  LogChannelPicker(Component invoker, Consumer<List<String>> onChange, Runnable onCleared) {
    this.invoker = invoker;
    this.onChange = onChange;
    this.onCleared = onCleared;
    configureFilter();
    configureList();
    buildPopup();
  }

  void show(List<LogChannelOption> options, Collection<String> selected) {
    this.options = List.copyOf(options);
    selectedKeys.clear();
    selected.forEach(name -> selectedKeys.add(LogChannelOption.key(name)));
    filterField.setText("");
    refreshList();

    popup.setVisible(false);
    popup.show(invoker, 0, invoker.getHeight());
    focusFilter();
  }

  void hide() {
    popup.setVisible(false);
  }

  private void configureFilter() {
    filterField.putClientProperty(
        FlatClientProperties.PLACEHOLDER_TEXT,
        message("logViewer.channelPicker.placeholder.filter"));
    filterField.setToolTipText(message("logViewer.channelPicker.tooltip.filter"));
    filterField
        .getDocument()
        .addDocumentListener(
            new DocumentListener() {
              @Override
              public void insertUpdate(DocumentEvent e) {
                refreshList();
              }

              @Override
              public void removeUpdate(DocumentEvent e) {
                refreshList();
              }

              @Override
              public void changedUpdate(DocumentEvent e) {
                refreshList();
              }
            });
  }

  private void configureList() {
    list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    list.setVisibleRowCount(18);
    list.setCellRenderer(this::renderOption);
    list.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mousePressed(MouseEvent e) {
            if (!SwingUtilities.isLeftMouseButton(e)) return;
            int index = list.locationToIndex(e.getPoint());
            if (index < 0) return;
            Rectangle cell = list.getCellBounds(index, index);
            if (cell == null || !cell.contains(e.getPoint())) return;
            list.setSelectedIndex(index);
            toggle(index);
          }
        });
    bind(
        list,
        JComponent.WHEN_FOCUSED,
        KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0),
        "channel-picker-toggle",
        () -> toggle(list.getSelectedIndex()));
  }

  private void buildPopup() {
    JButton clearFilter = new JButton(message("common.button.clear"));
    clearFilter.setToolTipText(message("logViewer.channelPicker.tooltip.clearFilter"));
    clearFilter.addActionListener(e -> filterField.setText(""));

    JButton clearSelection = new JButton(message("common.button.clear"));
    clearSelection.setToolTipText(message("logViewer.channelPicker.tooltip.clearSelection"));
    clearSelection.addActionListener(
        e -> {
          selectedKeys.clear();
          applySelection();
          onCleared.run();
        });

    JButton done = new JButton(message("common.button.done"));
    done.setToolTipText(message("logViewer.channelPicker.tooltip.done"));
    done.addActionListener(e -> hide());

    JPanel searchRow =
        new JPanel(MigLayouts.fillXWithHideMode(0, 3, "[right][grow,fill][pref!]", "[]"));
    searchRow.add(new JLabel(message("logViewer.channelPicker.label.filter")), "");
    searchRow.add(filterField, MigConstraints.pushXGrowX());
    searchRow.add(clearFilter, "");

    JScrollPane scroll = new JScrollPane(list);
    scroll.setPreferredSize(new Dimension(420, 280));

    JPanel buttons =
        new JPanel(MigLayouts.fillXWithHideMode(0, 3, "[grow,fill][pref!][pref!]", "[]"));
    buttons.add(summary, MigConstraints.growX());
    buttons.add(clearSelection, "");
    buttons.add(done, "");

    JPanel root =
        new JPanel(
            MigLayouts.fillWrapWithHideMode(
                4, 1, 3, MigLayoutConstraints.GROW_FILL, "[]8[grow,fill]8[]"));
    root.add(searchRow, MigConstraints.growX());
    root.add(scroll, MigConstraints.growPushMinWidth0MinHeight(0));
    root.add(buttons, MigConstraints.growX());

    int anywhere = JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT;
    bind(
        root,
        anywhere,
        KeyStroke.getKeyStroke(KeyEvent.VK_F, InputEvent.CTRL_DOWN_MASK),
        "channel-picker-focus-filter",
        this::focusFilter);
    bind(
        root,
        anywhere,
        KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0),
        "channel-picker-done",
        done::doClick);
    bind(
        root,
        anywhere,
        KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
        "channel-picker-close",
        this::hide);

    popup.setBorder(
        BorderFactory.createCompoundBorder(
            BorderFactory.createEtchedBorder(), BorderFactory.createEmptyBorder(6, 6, 6, 6)));
    popup.add(root);
  }

  private static void bind(
      JComponent component, int condition, KeyStroke key, String name, Runnable action) {
    component.getInputMap(condition).put(key, name);
    component
        .getActionMap()
        .put(
            name,
            new AbstractAction() {
              @Override
              public void actionPerformed(ActionEvent e) {
                action.run();
              }
            });
  }

  private void focusFilter() {
    filterField.requestFocusInWindow();
    filterField.selectAll();
  }

  private Component renderOption(
      JList<? extends LogChannelOption> list,
      LogChannelOption option,
      int index,
      boolean isSelected,
      boolean cellHasFocus) {
    JCheckBox box = new JCheckBox(label(option), selectedKeys.contains(option.key()));
    box.setOpaque(true);
    box.setFocusPainted(false);
    box.setBackground(isSelected ? list.getSelectionBackground() : list.getBackground());
    box.setForeground(isSelected ? list.getSelectionForeground() : list.getForeground());
    return box;
  }

  private static String label(LogChannelOption option) {
    String open = option.open() ? message("logViewer.channelPicker.source.open") : "";
    String log = option.fromLog() ? message("logViewer.channelPicker.source.log") : "";
    String separator = open.isEmpty() || log.isEmpty() ? "" : ", ";
    return option.name() + "  (" + open + separator + log + ")";
  }

  private void refreshList() {
    model.clear();
    options.stream()
        .filter(option -> option.matches(filterField.getText()))
        .forEach(model::addElement);
    if (!model.isEmpty() && list.getSelectedIndex() < 0) {
      list.setSelectedIndex(0);
    }
    list.repaint();
    updateSummary();
  }

  private void toggle(int index) {
    if (index < 0 || index >= model.size()) return;
    String key = model.get(index).key();
    if (!selectedKeys.remove(key)) selectedKeys.add(key);
    list.repaint();
    applySelection();
  }

  private void applySelection() {
    List<String> channels =
        options.stream()
            .filter(option -> selectedKeys.contains(option.key()))
            .map(LogChannelOption::name)
            .sorted(String.CASE_INSENSITIVE_ORDER)
            .toList();
    if (channels.isEmpty()) {
      selectedKeys.clear();
      list.clearSelection();
    }
    onChange.accept(channels);
    updateSummary();
  }

  private void updateSummary() {
    summary.setText(
        message(
            "logViewer.channelPicker.summary", model.size(), options.size(), selectedKeys.size()));
  }

  private static String message(String code, Object... args) {
    return MESSAGES.text(code, args);
  }
}

package cafe.woden.ircclient.ui.settings.theme;

import cafe.woden.ircclient.config.api.UiSettingsRuntimeConfigPort;
import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.settings.PreferencesUiSupport;
import cafe.woden.ircclient.ui.settings.SettingsDocumentListener;
import cafe.woden.ircclient.ui.settings.SettingsValueSupport;
import cafe.woden.ircclient.ui.settings.UiSettings;
import cafe.woden.ircclient.ui.settings.UiSettingsBus;
import cafe.woden.ircclient.ui.settings.theme.spi.ThemeOption;
import cafe.woden.ircclient.ui.settings.theme.spi.ThemePack;
import cafe.woden.ircclient.ui.settings.theme.spi.ThemeTone;
import cafe.woden.ircclient.ui.util.UiColorKeys;
import com.formdev.flatlaf.FlatClientProperties;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Window;
import java.awt.event.ActionListener;
import java.util.Arrays;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;
import org.jmolecules.architecture.layered.InterfaceLayer;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

@Component
@InterfaceLayer
@Lazy
public class ThemeSelectionDialog {
  private static final UiMessages MESSAGES = UiMessages.bundledDefaults();

  private record ToneChoice(String label, ThemeTone tone) {
    @Override
    public String toString() {
      return label;
    }
  }

  private record PackChoice(String label, ThemePack pack) {
    @Override
    public String toString() {
      return label;
    }
  }

  private final ThemeManager themeManager;
  private final UiSettingsBus settingsBus;
  private final UiSettingsRuntimeConfigPort runtimeConfig;

  private JDialog dialog;
  private JList<ThemeOption> themeList;
  private JEditorPane transcriptPreview;
  private String committedThemeId;
  private String previewThemeId;

  private Timer previewTimer;
  private String pendingPreviewThemeId;

  public ThemeSelectionDialog(
      ThemeManager themeManager,
      UiSettingsBus settingsBus,
      UiSettingsRuntimeConfigPort runtimeConfig) {
    this.themeManager = themeManager;
    this.settingsBus = settingsBus;
    this.runtimeConfig = runtimeConfig;
  }

  public void open(Window owner) {
    if (!SwingUtilities.isEventDispatchThread()) {
      SwingUtilities.invokeLater(() -> open(owner));
      return;
    }

    if (dialog != null && dialog.isShowing()) {
      dialog.toFront();
      dialog.requestFocus();
      return;
    }

    UiSettings cur = settingsBus.get();
    committedThemeId = ThemeIdUtils.normalizeThemeId(cur != null ? cur.theme() : null);
    previewThemeId = committedThemeId;

    // Use curated themes by default, but allow the selector to expand to all IntelliJ themes.
    // This keeps menus/dropdowns compact while still letting power users browse everything.
    JCheckBox allIntelliJ = new JCheckBox(MESSAGES.text("themeSelection.allIntelliJ"));
    allIntelliJ.setToolTipText(MESSAGES.text("themeSelection.allIntelliJ.tooltip"));

    ThemeOption[] allThemes = themeManager.themesForPicker(false);

    DefaultListModel<ThemeOption> model = new DefaultListModel<>();

    JComboBox<ToneChoice> toneFilter =
        new JComboBox<>(
            new ToneChoice[] {
              new ToneChoice(MESSAGES.text("themeSelection.filter.tone.all"), null),
              new ToneChoice(toneLabel(ThemeTone.DARK), ThemeTone.DARK),
              new ToneChoice(toneLabel(ThemeTone.LIGHT), ThemeTone.LIGHT),
              new ToneChoice(toneLabel(ThemeTone.SYSTEM), ThemeTone.SYSTEM)
            });

    JComboBox<PackChoice> packFilter =
        new JComboBox<>(
            new PackChoice[] {
              new PackChoice(MESSAGES.text("themeSelection.filter.pack.all"), null),
              new PackChoice(packLabel(ThemePack.SYSTEM), ThemePack.SYSTEM),
              new PackChoice(packLabel(ThemePack.FLATLAF), ThemePack.FLATLAF),
              new PackChoice(packLabel(ThemePack.DARKLAF), ThemePack.DARKLAF),
              new PackChoice(packLabel(ThemePack.RETRO), ThemePack.RETRO),
              new PackChoice(packLabel(ThemePack.MODERN), ThemePack.MODERN),
              new PackChoice(packLabel(ThemePack.IRCAFE), ThemePack.IRCAFE),
              new PackChoice(packLabel(ThemePack.INTELLIJ), ThemePack.INTELLIJ),
              new PackChoice(packLabel(ThemePack.PLUGIN), ThemePack.PLUGIN)
            });

    JTextField search = new JTextField(14);
    PreferencesUiSupport.placeholder(search, MESSAGES.text("themeSelection.search.placeholder"));

    JLabel count = new JLabel();
    count.putClientProperty(
        FlatClientProperties.STYLE, "font: -1; foreground: $Label.disabledForeground");

    Runnable refresh =
        () -> {
          String keepId = ThemeIdUtils.normalizeThemeId(selectedThemeId());
          ThemeOption[] pool = themeManager.themesForPicker(allIntelliJ.isSelected());
          rebuildModel(
              model,
              pool,
              (ToneChoice) toneFilter.getSelectedItem(),
              (PackChoice) packFilter.getSelectedItem(),
              search.getText());
          count.setText(MESSAGES.text("themeSelection.count", model.getSize(), pool.length));
          selectThemeInList(keepId);
        };

    ActionListener filterListener = e -> refresh.run();
    toneFilter.addActionListener(filterListener);
    packFilter.addActionListener(filterListener);
    allIntelliJ.addActionListener(filterListener);
    search.getDocument().addDocumentListener(new SettingsDocumentListener(refresh));

    // initial fill
    rebuildModel(
        model,
        allThemes,
        (ToneChoice) toneFilter.getSelectedItem(),
        (PackChoice) packFilter.getSelectedItem(),
        search.getText());
    count.setText(MESSAGES.text("themeSelection.count", model.getSize(), allThemes.length));

    themeList = new JList<>(model);
    themeList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    themeList.setCellRenderer(
        (list, value, index, isSelected, cellHasFocus) -> {
          JLabel l =
              (JLabel)
                  new DefaultListCellRenderer()
                      .getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
          if (value != null) {
            String pack = packLabel(value.pack());
            String tone = toneLabel(value.tone());
            l.setText(
                "<html>"
                    + esc(value.label())
                    + " <span style='color:gray'>&mdash; "
                    + esc(pack)
                    + "</span></html>");
            l.setToolTipText(MESSAGES.text("themeSelection.theme.tooltip", tone, pack));
          }
          return l;
        });

    selectThemeInList(committedThemeId);

    // NOTE: Applying a LookAndFeel *inside* the list selection callback can cause the list UI
    // to be uninstalled while Swing is still dispatching the same selection event.
    // BasicListUI's internal handler then sees a null "list" and throws an NPE.
    //
    // Fix: debounce + defer the live preview until after the current event finishes.
    ensurePreviewTimer();
    themeList.addListSelectionListener(
        e -> {
          if (e.getValueIsAdjusting()) return;
          schedulePreview(ThemeIdUtils.normalizeThemeId(selectedThemeId()));
        });

    JPanel filterBar =
        PreferencesUiSupport.leftComponentRow(
            6,
            0,
            new JLabel(MESSAGES.text("themeSelection.filter.tone.label")),
            toneFilter,
            new JLabel(MESSAGES.text("themeSelection.filter.pack.label")),
            packFilter,
            allIntelliJ,
            search,
            count);

    JScrollPane listScroll = new JScrollPane(themeList);
    listScroll.setPreferredSize(new Dimension(250, 280));

    JPanel listPanel = new JPanel(new BorderLayout(8, 8));
    listPanel.add(new JLabel(MESSAGES.text("themeSelection.list.title")), BorderLayout.NORTH);
    listPanel.add(listScroll, BorderLayout.CENTER);

    transcriptPreview = new JEditorPane("text/html", "");
    transcriptPreview.setEditable(false);
    transcriptPreview.setFocusable(false);
    transcriptPreview.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
    // Avoid FlatLaf style parsing here so cross-LAF previews (e.g. DarkLaf -> FlatLaf) stay robust.
    transcriptPreview.setBorder(BorderFactory.createEmptyBorder());
    refreshTranscriptPreview();

    JScrollPane previewScroll = new JScrollPane(transcriptPreview);
    previewScroll.setPreferredSize(new Dimension(420, 280));

    JLabel previewTitle = new JLabel(MESSAGES.text("themeSelection.preview.title"));
    previewTitle.putClientProperty(FlatClientProperties.STYLE, "font: -1");

    JPanel previewPanel = new JPanel(new BorderLayout(0, 6));
    previewPanel.add(previewTitle, BorderLayout.NORTH);
    previewPanel.add(previewScroll, BorderLayout.CENTER);

    JButton apply =
        PreferencesUiSupport.buttonWithIcon(MESSAGES.text("common.button.apply"), "check");
    JButton ok = PreferencesUiSupport.buttonWithIcon(MESSAGES.text("common.button.ok"), "check");
    JButton cancel =
        PreferencesUiSupport.buttonWithIcon(MESSAGES.text("common.button.cancel"), "close");
    apply.putClientProperty(FlatClientProperties.BUTTON_TYPE, "primary");

    apply.addActionListener(e -> commitSelectedTheme());
    ok.addActionListener(
        e -> {
          commitSelectedTheme();
          closeDialog();
        });
    cancel.addActionListener(e -> closeDialog());

    JPanel buttons = PreferencesUiSupport.rightComponentRow(5, 5, apply, ok, cancel);

    JLabel help = new JLabel(MESSAGES.text("themeSelection.help"));
    help.putClientProperty(FlatClientProperties.STYLE, "font: -1");

    JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, listPanel, previewPanel);
    split.setContinuousLayout(true);
    split.setOneTouchExpandable(true);
    split.setResizeWeight(0.36);
    split.setBorder(BorderFactory.createEmptyBorder());

    JPanel top = new JPanel(new BorderLayout(0, 6));
    top.add(help, BorderLayout.NORTH);
    top.add(filterBar, BorderLayout.SOUTH);

    JPanel root = new JPanel(new BorderLayout(10, 10));
    root.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
    root.add(top, BorderLayout.NORTH);
    root.add(split, BorderLayout.CENTER);
    root.add(buttons, BorderLayout.SOUTH);

    dialog =
        new JDialog(
            owner, MESSAGES.text("themeSelection.title"), JDialog.ModalityType.APPLICATION_MODAL);
    dialog.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
    dialog.addWindowListener(
        new java.awt.event.WindowAdapter() {
          @Override
          public void windowClosing(java.awt.event.WindowEvent e) {
            closeDialog();
          }
        });
    dialog.setContentPane(root);
    dialog.pack();
    dialog.setMinimumSize(new Dimension(760, 430));
    split.setDividerLocation(0.36);
    dialog.setLocationRelativeTo(owner);
    dialog.setVisible(true);
  }

  private static String toneLabel(ThemeTone tone) {
    return switch (tone) {
      case SYSTEM -> MESSAGES.text("themeSelection.tone.system");
      case DARK -> MESSAGES.text("themeSelection.tone.dark");
      case LIGHT -> MESSAGES.text("themeSelection.tone.light");
    };
  }

  private static String packLabel(ThemePack pack) {
    return switch (pack) {
      case SYSTEM -> MESSAGES.text("themeSelection.pack.system");
      case FLATLAF -> MESSAGES.text("themeSelection.pack.flatLaf");
      case DARKLAF -> MESSAGES.text("themeSelection.pack.darkLaf");
      case RETRO -> MESSAGES.text("themeSelection.pack.retro");
      case MODERN -> MESSAGES.text("themeSelection.pack.modern");
      case IRCAFE -> MESSAGES.text("themeSelection.pack.ircafe");
      case INTELLIJ -> MESSAGES.text("themeSelection.pack.intellij");
      case PLUGIN -> MESSAGES.text("themeSelection.pack.plugin");
    };
  }

  private static void rebuildModel(
      DefaultListModel<ThemeOption> model,
      ThemeOption[] all,
      ToneChoice toneChoice,
      PackChoice packChoice,
      String queryRaw) {
    ThemeTone tone = toneChoice != null ? toneChoice.tone() : null;
    ThemePack pack = packChoice != null ? packChoice.pack() : null;
    String q = SettingsValueSupport.lowerTrimmedString(queryRaw);

    model.clear();
    Arrays.stream(all)
        .filter(o -> o != null)
        .filter(o -> tone == null || o.tone() == tone)
        .filter(o -> pack == null || o.pack() == pack)
        .filter(
            o ->
                q.isEmpty()
                    || o.label().toLowerCase().contains(q)
                    || o.id().toLowerCase().contains(q))
        .forEach(model::addElement);
  }

  private static String esc(String s) {
    if (s == null) return "";
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }

  private void commitSelectedTheme() {
    String next = ThemeIdUtils.normalizeThemeId(selectedThemeId());
    if (next.isBlank()) return;

    UiSettings cur = settingsBus.get();
    if (cur == null) return;

    if (!ThemeIdUtils.sameTheme(cur.theme(), next)) {
      UiSettings updated = cur.withTheme(next);
      settingsBus.set(updated);
      runtimeConfig.rememberUiSettings(
          updated.theme(), updated.chatFontFamily(), updated.chatFontSize());
    }

    if (!ThemeIdUtils.sameTheme(committedThemeId, next)) {
      themeManager.applyTheme(next);
      committedThemeId = next;
      refreshTranscriptPreview();
    }
  }

  private void selectThemeInList(String id) {
    if (themeList == null) return;
    String wanted = ThemeIdUtils.normalizeThemeId(id);
    for (int i = 0; i < themeList.getModel().getSize(); i++) {
      ThemeOption opt = themeList.getModel().getElementAt(i);
      if (opt != null && ThemeIdUtils.sameTheme(opt.id(), wanted)) {
        themeList.setSelectedIndex(i);
        themeList.ensureIndexIsVisible(i);
        return;
      }
    }
    for (int i = 0; i < themeList.getModel().getSize(); i++) {
      ThemeOption opt = themeList.getModel().getElementAt(i);
      if (opt != null && ThemeIdUtils.sameTheme(opt.id(), "darcula")) {
        themeList.setSelectedIndex(i);
        themeList.ensureIndexIsVisible(i);
        return;
      }
    }
    for (int i = 0; i < themeList.getModel().getSize(); i++) {
      ThemeOption opt = themeList.getModel().getElementAt(i);
      if (opt != null && ThemeIdUtils.sameTheme(opt.id(), "dark")) {
        themeList.setSelectedIndex(i);
        themeList.ensureIndexIsVisible(i);
        return;
      }
    }
    if (themeList.getModel().getSize() > 0) {
      themeList.setSelectedIndex(0);
    }
  }

  private String selectedThemeId() {
    ThemeOption sel = themeList != null ? themeList.getSelectedValue() : null;
    if (sel == null) return committedThemeId;
    return sel.id();
  }

  private void closeDialog() {
    if (dialog != null) {
      stopPreviewTimer();
      String committed = ThemeIdUtils.normalizeThemeId(committedThemeId);
      String preview = ThemeIdUtils.normalizeThemeId(previewThemeId);
      if (!ThemeIdUtils.sameTheme(committed, preview)) {
        themeManager.applyTheme(committed);
        previewThemeId = committed;
        refreshTranscriptPreview();
      }
      dialog.dispose();
      dialog = null;
      transcriptPreview = null;
    }
  }

  private void ensurePreviewTimer() {
    if (previewTimer != null) return;

    // Debounce live previews so quick scrolling/searching doesn't thrash LookAndFeel updates.
    // Timer events run on the EDT.
    previewTimer = new Timer(175, e -> applyPendingPreview());
    previewTimer.setRepeats(false);
  }

  private void schedulePreview(String next) {
    if (dialog == null || !dialog.isShowing() || themeList == null) return;

    String wanted = ThemeIdUtils.normalizeThemeId(next);
    if (ThemeIdUtils.sameTheme(previewThemeId, wanted)) return;

    pendingPreviewThemeId = wanted;
    ensurePreviewTimer();
    previewTimer.restart();
  }

  private void applyPendingPreview() {
    if (dialog == null || !dialog.isShowing() || themeList == null) return;
    String pending = ThemeIdUtils.normalizeThemeId(pendingPreviewThemeId);
    if (pending.isBlank()) return;

    // Only preview if the pending theme is still the current selection.
    String current = ThemeIdUtils.normalizeThemeId(selectedThemeId());
    if (!ThemeIdUtils.sameTheme(current, pending)) return;
    if (ThemeIdUtils.sameTheme(previewThemeId, pending)) return;

    // Defer one more turn just to ensure we never apply LAF while Swing is mid-dispatch.
    SwingUtilities.invokeLater(
        () -> {
          if (dialog == null || !dialog.isShowing() || themeList == null) return;
          String stillSelected = ThemeIdUtils.normalizeThemeId(selectedThemeId());
          if (!ThemeIdUtils.sameTheme(stillSelected, pending)) return;
          if (ThemeIdUtils.sameTheme(previewThemeId, pending)) return;

          themeManager.applyTheme(pending);
          previewThemeId = pending;
          refreshTranscriptPreview();
        });
  }

  private void refreshTranscriptPreview() {
    if (transcriptPreview == null) return;

    Color panelBg =
        firstUiColor(
            Color.WHITE,
            UiColorKeys.PANEL_BACKGROUND,
            UiColorKeys.CONTROL,
            UiColorKeys.NIMBUS_BASE);
    // The transcript is a text pane, so its keys come first: the preview should sit on the same
    // surface, and use the same text colour, as the real thing.
    Color textBg =
        firstUiColor(
            panelBg,
            UiColorKeys.TEXT_PANE_BACKGROUND,
            UiColorKeys.TEXT_AREA_BACKGROUND,
            UiColorKeys.TEXT_COMPONENT_BACKGROUND,
            UiColorKeys.PANEL_BACKGROUND);
    Color textFg =
        firstUiColor(
            Color.BLACK,
            UiColorKeys.TEXT_PANE_FOREGROUND,
            UiColorKeys.TEXT_AREA_FOREGROUND,
            UiColorKeys.TEXT_COMPONENT_FOREGROUND,
            UiColorKeys.LABEL_FOREGROUND,
            UiColorKeys.TEXT_TEXT);
    Color accent =
        firstUiColor(
            new Color(0x2D, 0x6B, 0xFF),
            UiColorKeys.ACCENT_COLOR,
            UiColorKeys.COMPONENT_LINK_COLOR,
            UiColorKeys.COMPONENT_FOCUS_COLOR,
            UiColorKeys.TEXT_HIGHLIGHT);
    Color selectionBg =
        firstUiColor(
            null,
            UiColorKeys.LIST_SELECTION_BACKGROUND,
            UiColorKeys.TEXT_COMPONENT_SELECTION_BACKGROUND);
    Color selectionFg =
        firstUiColor(
            null,
            UiColorKeys.LIST_SELECTION_FOREGROUND,
            UiColorKeys.TEXT_COMPONENT_SELECTION_FOREGROUND);
    PreviewPalette palette = PreviewPalette.of(textBg, textFg, accent, selectionBg, selectionFg);

    String html =
        "<html><body style='margin:0;padding:10px;background:"
            + toHex(textBg)
            + ";color:"
            + toHex(textFg)
            + ";'>"
            + "<div style='color:"
            + toHex(palette.system())
            + ";'>[12:41] *** "
            + esc(MESSAGES.text("themeSelection.preview.line.connected"))
            + "</div>"
            + "<div><span style='color:"
            + toHex(palette.muted())
            + ";'>[12:42]</span> "
            + "<span style='color:"
            + toHex(palette.nick())
            + ";'>&lt;alice&gt;</span> "
            + esc(MESSAGES.text("themeSelection.preview.line.alice"))
            + "</div>"
            + "<div><span style='color:"
            + toHex(palette.muted())
            + ";'>[12:42]</span> "
            + "<span style='color:"
            + toHex(palette.self())
            + ";'>&lt;bob&gt;</span> "
            + esc(MESSAGES.text("themeSelection.preview.line.bob"))
            + "</div>"
            + "<div style='margin-top:4px;padding:2px 4px;background:"
            + toHex(palette.highlightBg())
            + ";color:"
            + toHex(palette.highlightFg())
            + ";'>"
            + "<span style='color:"
            + toHex(palette.highlightMuted())
            + ";'>[12:43]</span> "
            + "<span style='color:"
            + toHex(palette.highlightNick())
            + ";'>&lt;dave&gt;</span> "
            + esc(MESSAGES.text("themeSelection.preview.line.highlight"))
            + "</div>"
            + "<div style='color:"
            + toHex(palette.system())
            + ";'>[12:44] * "
            + esc(MESSAGES.text("themeSelection.preview.line.action"))
            + "</div>"
            + "<div style='color:"
            + toHex(palette.invite())
            + ";'>[12:45] -- "
            + esc(MESSAGES.text("themeSelection.preview.line.invite"))
            + "</div>"
            + "</body></html>";

    transcriptPreview.setBackground(panelBg);
    transcriptPreview.setText(html);
    transcriptPreview.setCaretPosition(0);
  }

  /**
   * Colours of the sample transcript. The accent is a fill colour in most themes and is often too
   * close to the text surface to read as text, so everything drawn in it is held to a floor against
   * the surface it actually sits on.
   */
  record PreviewPalette(
      Color muted,
      Color system,
      Color nick,
      Color self,
      Color invite,
      Color highlightBg,
      Color highlightFg,
      Color highlightMuted,
      Color highlightNick) {

    static final double MIN_TEXT_CONTRAST = 4.5;
    // Same floor the transcript itself holds timestamps to.
    static final double MIN_TIMESTAMP_CONTRAST = 4.5;

    static PreviewPalette of(
        Color textBg, Color textFg, Color accent, Color highlightBg, Color highlightFg) {
      Color rowBg = highlightBg != null ? highlightBg : ThemeColorUtils.mix(textBg, accent, 0.33);
      Color rowFg =
          readable(highlightFg != null ? highlightFg : ThemeColorUtils.bestTextColor(rowBg), rowBg);
      Color nick = readable(ThemeColorUtils.mix(accent, textFg, 0.20), textBg);
      return new PreviewPalette(
          timestamp(ThemeColorUtils.mix(textFg, textBg, 0.45), textBg),
          readable(ThemeColorUtils.mix(textFg, textBg, 0.30), textBg),
          nick,
          readable(ThemeColorUtils.mix(accent, textFg, 0.35), textBg),
          readable(accent, textBg),
          rowBg,
          rowFg,
          timestamp(ThemeColorUtils.mix(rowFg, rowBg, 0.45), rowBg),
          readable(nick, rowBg));
    }

    private static Color readable(Color fg, Color bg) {
      return ThemeColorUtils.ensureContrastAgainstBackground(fg, bg, MIN_TEXT_CONTRAST);
    }

    private static Color timestamp(Color fg, Color bg) {
      return ThemeColorUtils.ensureContrastAgainstBackground(fg, bg, MIN_TIMESTAMP_CONTRAST);
    }
  }

  private static Color firstUiColor(Color fallback, String... keys) {
    for (String key : keys) {
      if (key == null || key.isBlank()) continue;
      Color c = UIManager.getColor(key);
      if (c != null) return c;
    }
    return fallback;
  }

  private static String toHex(Color c) {
    Color use = c != null ? c : Color.WHITE;
    return String.format("#%02X%02X%02X", use.getRed(), use.getGreen(), use.getBlue());
  }

  private void stopPreviewTimer() {
    if (previewTimer != null) {
      previewTimer.stop();
    }
    pendingPreviewThemeId = null;
  }
}

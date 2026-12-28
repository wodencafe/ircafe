package cafe.woden.ircclient.ui.interceptors;

import cafe.woden.ircclient.interceptors.api.InterceptorStorePort;
import cafe.woden.ircclient.model.BuiltInSound;
import cafe.woden.ircclient.model.InterceptorDefinition;
import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.util.MigConstraints;
import cafe.woden.ircclient.ui.util.MigLayoutConstraints;
import cafe.woden.ircclient.ui.util.MigLayouts;
import cafe.woden.ircclient.ui.util.SoundFileChooserSupport;
import java.awt.Window;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.io.File;
import java.util.Objects;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/** Controls for what an interceptor does on a hit: notify, play a sound or run a script. */
final class InterceptorActionsForm {

  private static final UiMessages MESSAGES = UiMessages.bundledDefaults();

  /** What the controls are set to. */
  record Actions(
      boolean statusBar,
      boolean toast,
      boolean sound,
      BuiltInSound builtInSound,
      boolean customSound,
      String customSoundPath,
      boolean script,
      String scriptPath,
      String scriptArgs,
      String scriptWorkingDirectory) {

    static final Actions NONE =
        new Actions(false, false, false, BuiltInSound.NOTIF_1, false, "", false, "", "", "");

    static Actions of(InterceptorDefinition definition) {
      return new Actions(
          definition.actionStatusBarEnabled(),
          definition.actionToastEnabled(),
          definition.actionSoundEnabled(),
          BuiltInSound.fromId(definition.actionSoundId()),
          definition.actionSoundUseCustom(),
          definition.actionSoundCustomPath(),
          definition.actionScriptEnabled(),
          definition.actionScriptPath(),
          definition.actionScriptArgs(),
          definition.actionScriptWorkingDirectory());
    }
  }

  private final InterceptorStorePort store;
  private final Runnable onChange;
  private final Consumer<String> status;

  private final JCheckBox statusBar = new JCheckBox(message("interceptors.action.statusBar"));
  private final JCheckBox toast = new JCheckBox(message("interceptors.action.desktopToast"));

  private final JCheckBox sound = new JCheckBox(message("interceptors.action.playSound"));
  private final JComboBox<BuiltInSound> builtInSound = new JComboBox<>(BuiltInSound.valuesForUi());
  private final JCheckBox customSound = new JCheckBox(message("interceptors.action.customFile"));
  private final JTextField customSoundPath = new JTextField();
  private final JButton browseSound = new JButton();
  private final JButton testSound = new JButton();

  private final JCheckBox script = new JCheckBox(message("interceptors.action.runScript"));
  private final JTextField scriptPath = new JTextField();
  private final JTextField scriptArgs = new JTextField();
  private final JTextField scriptWorkingDirectory = new JTextField();
  private final JButton browseScript = new JButton();
  private final JButton browseWorkingDirectory = new JButton();

  private final JPanel panel;
  private boolean editable;

  /**
   * @param onChange runs after the user changes a control
   * @param status shows the user what happened
   */
  InterceptorActionsForm(InterceptorStorePort store, Runnable onChange, Consumer<String> status) {
    this.store = store;
    this.onChange = onChange;
    this.status = status;
    configureControls();
    installListeners();
    panel = buildPanel();
  }

  JPanel panel() {
    return panel;
  }

  Actions actions() {
    return new Actions(
        statusBar.isSelected(),
        toast.isSelected(),
        sound.isSelected(),
        (BuiltInSound)
            Objects.requireNonNullElse(builtInSound.getSelectedItem(), BuiltInSound.NOTIF_1),
        customSound.isSelected(),
        customSoundPath.getText(),
        script.isSelected(),
        scriptPath.getText(),
        scriptArgs.getText(),
        scriptWorkingDirectory.getText());
  }

  void show(Actions actions) {
    statusBar.setSelected(actions.statusBar());
    toast.setSelected(actions.toast());
    sound.setSelected(actions.sound());
    builtInSound.setSelectedItem(actions.builtInSound());
    customSound.setSelected(actions.customSound());
    customSoundPath.setText(actions.customSoundPath());
    script.setSelected(actions.script());
    scriptPath.setText(actions.scriptPath());
    scriptArgs.setText(actions.scriptArgs());
    scriptWorkingDirectory.setText(actions.scriptWorkingDirectory());
    updateEnabledState();
  }

  void setEditable(boolean editable) {
    this.editable = editable;
    statusBar.setEnabled(editable);
    toast.setEnabled(editable);
    sound.setEnabled(editable);
    script.setEnabled(editable);
    updateEnabledState();
  }

  /** Runs an action when the user presses Enter in a field or leaves it. */
  static void onEnterAndBlur(JTextField field, Runnable action) {
    field.addActionListener(e -> action.run());
    field.addFocusListener(
        new FocusAdapter() {
          @Override
          public void focusLost(FocusEvent e) {
            action.run();
          }
        });
  }

  private void configureControls() {
    InterceptorComboRenderer.install(
        builtInSound, BuiltInSound.class, BuiltInSound::displayNameForUi);
    customSoundPath.setToolTipText(message("interceptors.soundCustomPath.tooltip"));
    customSoundPath.setEditable(false);
    scriptPath.setToolTipText(message("interceptors.scriptPath.tooltip"));
    scriptArgs.setToolTipText(message("interceptors.scriptArgs.tooltip"));
    scriptWorkingDirectory.setToolTipText(message("interceptors.scriptWorkingDirectory.tooltip"));

    InterceptorPanel.configureIconButton(
        testSound, "play", message("interceptors.button.testSound.tooltip"));
    InterceptorPanel.configureIconButton(
        browseSound, "folder-open", message("interceptors.button.browseSound.tooltip"));
    InterceptorPanel.configureIconButton(
        browseScript, "terminal", message("interceptors.button.browseScript.tooltip"));
    InterceptorPanel.configureIconButton(
        browseWorkingDirectory, "settings", message("interceptors.button.browseScriptCwd.tooltip"));
  }

  private void installListeners() {
    statusBar.addActionListener(e -> onChange.run());
    toast.addActionListener(e -> onChange.run());
    sound.addActionListener(e -> changed());
    builtInSound.addActionListener(e -> onChange.run());
    customSound.addActionListener(e -> changed());
    onEnterAndBlur(customSoundPath, onChange);
    script.addActionListener(e -> changed());
    onEnterAndBlur(scriptPath, onChange);
    onEnterAndBlur(scriptArgs, onChange);
    onEnterAndBlur(scriptWorkingDirectory, onChange);

    testSound.addActionListener(e -> previewSound());
    browseSound.addActionListener(e -> importCustomSound());
    browseScript.addActionListener(e -> chooseScript());
    browseWorkingDirectory.addActionListener(e -> chooseWorkingDirectory());
  }

  private JPanel buildPanel() {
    JPanel notifications =
        new JPanel(
            MigLayouts.fillXWrapWithHideMode(8, 2, 3, MigLayoutConstraints.GROW_FILL_PAIR, "[]"));
    notifications.setBorder(
        BorderFactory.createTitledBorder(message("interceptors.section.notifications")));
    notifications.add(statusBar, MigConstraints.growX());
    notifications.add(toast, MigConstraints.growX());

    JPanel soundSection = section("interceptors.section.sound");
    soundSection.add(sound, MigConstraints.span2GrowX());
    soundSection.add(testSound, MigConstraints.widthHeightAlignRightWrap(36, 28));
    soundSection.add(new JLabel(message("interceptors.field.builtInSound")));
    soundSection.add(builtInSound, MigConstraints.span2GrowXWrap());
    soundSection.add(customSound, MigConstraints.spanXWrap(3));
    soundSection.add(new JLabel(message("interceptors.field.file")));
    soundSection.add(customSoundPath, MigConstraints.growXPushXMinWidth0());
    soundSection.add(browseSound, MigConstraints.widthHeight(36, 28));

    JPanel scriptSection = section("interceptors.section.script");
    scriptSection.add(script, MigConstraints.spanXWrap(3));
    scriptSection.add(new JLabel(message("interceptors.field.path")));
    scriptSection.add(scriptPath, MigConstraints.growX());
    scriptSection.add(browseScript, MigConstraints.widthHeight(36, 28));
    scriptSection.add(new JLabel(message("interceptors.field.args")));
    scriptSection.add(scriptArgs, MigConstraints.span2GrowXWrap());
    scriptSection.add(new JLabel(message("interceptors.field.cwd")));
    scriptSection.add(scriptWorkingDirectory, MigConstraints.growX());
    scriptSection.add(browseWorkingDirectory, MigConstraints.widthHeight(36, 28));

    JPanel all =
        new JPanel(
            MigLayouts.fillXWrapWithHideMode(
                "8 10 8 10", 1, 3, MigLayoutConstraints.GROW_FILL, MigLayouts.rows(3, 8)));
    all.add(notifications, MigConstraints.growX());
    all.add(soundSection, MigConstraints.growX());
    all.add(scriptSection, MigConstraints.growX());
    return all;
  }

  private static JPanel section(String titleCode) {
    JPanel section =
        new JPanel(
            MigLayouts.fillXWrapWithHideMode(
                8, 3, 3, "[pref!][grow,fill][pref!]", MigLayouts.rows(3, 6)));
    section.setBorder(BorderFactory.createTitledBorder(message(titleCode)));
    return section;
  }

  private void changed() {
    updateEnabledState();
    onChange.run();
  }

  private void updateEnabledState() {
    boolean soundOn = editable && sound.isSelected();
    boolean custom = customSound.isSelected();
    testSound.setEnabled(soundOn);
    builtInSound.setEnabled(soundOn && !custom);
    customSound.setEnabled(soundOn);
    customSoundPath.setEnabled(soundOn && custom);
    browseSound.setEnabled(soundOn && custom);

    boolean scriptOn = editable && script.isSelected();
    scriptPath.setEnabled(scriptOn);
    scriptArgs.setEnabled(scriptOn);
    scriptWorkingDirectory.setEnabled(scriptOn);
    browseScript.setEnabled(scriptOn);
    browseWorkingDirectory.setEnabled(scriptOn);
  }

  private void previewSound() {
    Actions actions = actions();
    store.previewSoundOverride(
        actions.builtInSound().name(), actions.customSound(), actions.customSoundPath());
  }

  private void importCustomSound() {
    File selected =
        SoundFileChooserSupport.chooseSoundFile(
                window(),
                SoundFileChooserSupport.soundDialogTitle(
                    message("interceptors.sound.chooseDialogSubject"),
                    store.soundFileExtensionProviders()),
                store.soundFileExtensionProviders())
            .orElse(null);
    if (selected == null) return;

    try {
      String path = store.importInterceptorCustomSoundFile(selected);
      if (path == null || path.isBlank()) return;
      customSoundPath.setText(path);
      customSound.setSelected(true);
      sound.setSelected(true);
      changed();
      status.accept(message("interceptors.status.importedCustomSound", path));
    } catch (Exception ex) {
      String msg = Objects.toString(ex.getMessage(), ex.getClass().getSimpleName());
      JOptionPane.showMessageDialog(
          window(),
          message("interceptors.sound.importFailed.message", msg),
          message("interceptors.sound.importFailed.title"),
          JOptionPane.ERROR_MESSAGE);
    }
  }

  private void chooseScript() {
    JFileChooser chooser = new JFileChooser();
    chooser.setDialogTitle(message("interceptors.script.chooseDialogTitle"));
    chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
    chooser.setAcceptAllFileFilterUsed(true);
    String current = scriptPath.getText().trim();
    if (!current.isEmpty()) {
      File file = new File(current);
      openFolder(chooser, file.isDirectory() ? file : file.getParentFile());
      if (!file.isDirectory()) chooser.setSelectedFile(file);
    }
    chooseInto(scriptPath, chooser);
  }

  private void chooseWorkingDirectory() {
    JFileChooser chooser = new JFileChooser();
    chooser.setDialogTitle(message("interceptors.script.chooseWorkingDirectoryTitle"));
    chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
    chooser.setAcceptAllFileFilterUsed(false);
    String current = scriptWorkingDirectory.getText().trim();
    if (!current.isEmpty()) {
      File folder = new File(current);
      openFolder(chooser, folder.isDirectory() ? folder : folder.getParentFile());
      if (folder.isDirectory()) chooser.setSelectedFile(folder);
    }
    chooseInto(scriptWorkingDirectory, chooser);
  }

  private static void openFolder(JFileChooser chooser, File folder) {
    if (folder != null && folder.isDirectory()) chooser.setCurrentDirectory(folder);
  }

  private void chooseInto(JTextField field, JFileChooser chooser) {
    if (chooser.showOpenDialog(window()) != JFileChooser.APPROVE_OPTION) return;
    File selected = chooser.getSelectedFile();
    if (selected == null) return;
    field.setText(selected.getAbsolutePath());
    script.setSelected(true);
    changed();
  }

  private Window window() {
    return SwingUtilities.getWindowAncestor(panel);
  }

  private static String message(String code, Object... args) {
    return MESSAGES.text(code, args);
  }
}

package cafe.woden.ircclient.ui.interceptors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.interceptors.api.InterceptorStorePort;
import cafe.woden.ircclient.model.BuiltInSound;
import cafe.woden.ircclient.model.InterceptorDefinition;
import cafe.woden.ircclient.model.InterceptorRule;
import cafe.woden.ircclient.model.InterceptorRuleMode;
import io.reactivex.rxjava3.core.Flowable;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.Predicate;
import javax.swing.AbstractButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Changes what an interceptor does on a hit, through its panel. */
class InterceptorActionsFormFunctionalTest {

  private static final long TIMEOUT_MS = 15_000;

  @TempDir Path folder;

  private final InterceptorStorePort store = mock(InterceptorStorePort.class);
  private volatile InterceptorDefinition saved =
      definition(false, BuiltInSound.NOTIF_1, false, "", false, "", "", "");
  private volatile String importedPath = "sounds/ping.wav";
  private InterceptorPanel panel;

  @BeforeEach
  void setUp() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless());
    when(store.changes()).thenReturn(Flowable.never());
    when(store.interceptor("libera", "int-1")).thenAnswer(call -> saved);
    when(store.listHits(anyString(), anyString(), anyInt())).thenReturn(List.of());
    when(store.soundFileExtensionProviders()).thenReturn(List.of());
    when(store.saveInterceptor(anyString(), any()))
        .thenAnswer(
            call -> {
              saved = call.getArgument(1);
              return true;
            });
    when(store.importInterceptorCustomSoundFile(any()))
        .thenAnswer(
            call -> {
              if (importedPath == null) throw new IllegalStateException("not a sound");
              return importedPath;
            });
  }

  @AfterEach
  void tearDown() throws Exception {
    onEdt(
        () -> {
          if (panel != null) panel.close();
          for (Window window : Window.getWindows()) window.dispose();
          return null;
        });
  }

  @Test
  void showsAndSavesEveryAction() throws Exception {
    saved = definition(true, BuiltInSound.TOPIC_CHANGED_1, false, "a.wav", true, "/s", "-x", "/w");
    open();

    assertTrue(onEdt(() -> checkbox("Play sound").isSelected()));
    assertEquals(BuiltInSound.TOPIC_CHANGED_1, onEdt(() -> sounds().getSelectedItem()));
    assertEquals("a.wav", onEdt(() -> field("Custom sound path").getText()));
    assertEquals("/s", onEdt(() -> field("Executable script").getText()));
    assertEquals("-x", onEdt(() -> field("Optional script arguments").getText()));
    assertEquals("/w", onEdt(() -> field("Optional working directory").getText()));

    onEdt(
        () -> {
          checkbox("Status bar notice").doClick();
          checkbox("Desktop toast").doClick();
          sounds().setSelectedItem(BuiltInSound.USER_JOINED);
          field("Executable script").setText("/other");
          field("Executable script").postActionEvent();
          return null;
        });

    InterceptorDefinition expected =
        definition(true, BuiltInSound.USER_JOINED, false, "a.wav", true, "/other", "-x", "/w");
    assertEquals(expected.actionSoundId(), saved.actionSoundId());
    assertTrue(saved.actionStatusBarEnabled());
    assertTrue(saved.actionToastEnabled());
    assertTrue(saved.actionSoundEnabled());
    assertEquals("a.wav", saved.actionSoundCustomPath());
    assertTrue(saved.actionScriptEnabled());
    assertEquals("/other", saved.actionScriptPath());
    assertEquals("-x", saved.actionScriptArgs());
    assertEquals("/w", saved.actionScriptWorkingDirectory());
  }

  @Test
  void onlyOffersControlsForActionsThatAreOn() throws Exception {
    open();
    assertEquals("", onEdt(this::enabledControls));

    onEdt(() -> click(checkbox("Play sound")));
    assertEquals("sound custom test", onEdt(this::enabledControls));

    onEdt(() -> click(checkbox("Custom file")));
    assertEquals("custom path browse test", onEdt(this::enabledControls));

    onEdt(() -> click(checkbox("Play sound")));
    onEdt(() -> click(checkbox("Run script")));
    assertEquals("script args cwd browse-script browse-cwd", onEdt(this::enabledControls));

    onEdt(
        () -> {
          panel.setInterceptorTarget("libera", "");
          return null;
        });
    assertEquals("", onEdt(this::enabledControls));
    assertFalse(onEdt(() -> checkbox("Run script").isEnabled()));
  }

  @Test
  void savesASoundThatSuitsTheRulesUntilOneIsChosen() throws Exception {
    open();

    onEdt(() -> click(checkbox("Play sound")));
    assertEquals(BuiltInSound.NOTICE_RECEIVED_1.name(), saved.actionSoundId());

    onEdt(() -> click(checkbox("Custom file")));
    assertEquals(BuiltInSound.NOTIF_1.name(), saved.actionSoundId());

    onEdt(() -> click(byTooltip("Test selected sound")));
    verify(store).previewSoundOverride(BuiltInSound.NOTIF_1.name(), true, "");
  }

  @Test
  void importsACustomSound() throws Exception {
    saved = definition(true, BuiltInSound.NOTIF_1, false, "", false, "", "", "");
    open();
    onEdt(() -> click(checkbox("Custom file")));
    File sound = Files.createFile(folder.resolve("ping.wav")).toFile();

    choose("Browse/import custom sound file", sound);
    assertEquals("sounds/ping.wav", saved.actionSoundCustomPath());
    verify(store).importInterceptorCustomSoundFile(sound);
    assertTrue(onEdt(() -> hasLabel("Imported custom sound: sounds/ping.wav")));

    importedPath = null;
    choose("Browse/import custom sound file", sound);
    JDialog error = awaitDialog("Import failed");
    onEdt(
        () -> {
          error.dispose();
          return null;
        });
    assertEquals("sounds/ping.wav", saved.actionSoundCustomPath());
  }

  @Test
  void choosesTheScriptAndItsFolderStartingFromTheCurrentOnes() throws Exception {
    Path script = Files.createFile(folder.resolve("run.sh"));
    Path work = Files.createDirectory(folder.resolve("work"));
    saved =
        definition(
            false, BuiltInSound.NOTIF_1, false, "", true, script.toString(), "", work.toString());
    open();

    JFileChooser scripts = openChooser("Browse for script/program");
    assertEquals(folder.toFile(), onEdt(scripts::getCurrentDirectory));
    assertEquals(script.toFile(), onEdt(scripts::getSelectedFile));
    File other = Files.createFile(folder.resolve("other.sh")).toFile();
    approve(scripts, other);
    assertEquals(other.getPath(), saved.actionScriptPath());

    JFileChooser folders = openChooser("Browse for script working directory");
    assertEquals(work.toFile(), onEdt(folders::getSelectedFile));
    File elsewhere = Files.createDirectory(folder.resolve("elsewhere")).toFile();
    approve(folders, elsewhere);
    assertEquals(elsewhere.getPath(), saved.actionScriptWorkingDirectory());
    verify(store, never()).importInterceptorCustomSoundFile(any());
  }

  private void open() throws Exception {
    onEdt(
        () -> {
          panel = new InterceptorPanel(store);
          JFrame frame = new JFrame("Interceptor actions test");
          frame.add(panel);
          frame.setSize(1000, 700);
          frame.setVisible(true);
          panel.setInterceptorTarget("libera", "int-1");
          return null;
        });
    await(() -> checkbox("Play sound").isEnabled());
  }

  private String enabledControls() {
    StringBuilder out = new StringBuilder();
    add(out, "sound", sounds());
    add(out, "custom", checkbox("Custom file"));
    add(out, "path", field("Custom sound path"));
    add(out, "browse", byTooltip("Browse/import custom sound file"));
    add(out, "test", byTooltip("Test selected sound"));
    add(out, "script", field("Executable script"));
    add(out, "args", field("Optional script arguments"));
    add(out, "cwd", field("Optional working directory"));
    add(out, "browse-script", byTooltip("Browse for script/program"));
    add(out, "browse-cwd", byTooltip("Browse for script working directory"));
    return out.toString().trim();
  }

  private static void add(StringBuilder out, String name, Component control) {
    if (control.isEnabled()) out.append(name).append(' ');
  }

  private JCheckBox checkbox(String text) {
    return find(panel, JCheckBox.class, c -> text.equals(c.getText()));
  }

  private JTextField field(String tooltip) {
    return find(
        panel,
        JTextField.class,
        f -> f.getToolTipText() != null && f.getToolTipText().startsWith(tooltip));
  }

  private JComboBox<?> sounds() {
    return find(panel, JComboBox.class, c -> c.getItemAt(0) instanceof BuiltInSound);
  }

  private AbstractButton byTooltip(String tooltip) {
    return find(panel, AbstractButton.class, b -> tooltip.equals(b.getToolTipText()));
  }

  private boolean hasLabel(String text) {
    return search(panel, JLabel.class, l -> text.equals(l.getText())) != null;
  }

  private void choose(String tooltip, File file) throws Exception {
    approve(openChooser(tooltip), file);
  }

  private JFileChooser openChooser(String tooltip) throws Exception {
    SwingUtilities.invokeLater(onEdt(() -> byTooltip(tooltip))::doClick);
    JFileChooser[] found = new JFileChooser[1];
    await(
        () -> {
          for (Window window : Window.getWindows()) {
            if (window instanceof JDialog dialog && dialog.isShowing()) {
              found[0] = search(dialog, JFileChooser.class, c -> true);
              if (found[0] != null) return true;
            }
          }
          return false;
        });
    return found[0];
  }

  private static void approve(JFileChooser chooser, File file) throws Exception {
    Window dialog = onEdt(() -> SwingUtilities.getWindowAncestor(chooser));
    SwingUtilities.invokeLater(
        () -> {
          chooser.setSelectedFile(file);
          chooser.approveSelection();
        });
    await(() -> !dialog.isShowing());
    // Whatever opened the window carries on in its own event, which ends before this one runs.
    onEdt(() -> null);
  }

  private static JDialog awaitDialog(String title) throws Exception {
    JDialog[] found = new JDialog[1];
    await(
        () -> {
          for (Window window : Window.getWindows()) {
            if (window instanceof JDialog dialog
                && dialog.isShowing()
                && title.equals(dialog.getTitle())) {
              found[0] = dialog;
              return true;
            }
          }
          return false;
        });
    return found[0];
  }

  private static InterceptorDefinition definition(
      boolean sound,
      BuiltInSound soundId,
      boolean customSound,
      String customPath,
      boolean script,
      String scriptPath,
      String scriptArgs,
      String scriptFolder) {
    return new InterceptorDefinition(
        "int-1",
        "Watcher",
        true,
        "libera",
        InterceptorRuleMode.ALL,
        "",
        InterceptorRuleMode.NONE,
        "",
        sound,
        false,
        false,
        soundId.name(),
        customSound,
        customPath,
        script,
        scriptPath,
        scriptArgs,
        scriptFolder,
        List.of(
            new InterceptorRule(
                true,
                "Rule",
                "message,notice",
                InterceptorRuleMode.LIKE,
                "",
                InterceptorRuleMode.LIKE,
                "",
                InterceptorRuleMode.GLOB,
                "")));
  }

  private static Object click(AbstractButton button) {
    button.doClick();
    return null;
  }

  private static <T extends Component> T find(
      Container parent, Class<T> type, Predicate<T> matches) {
    T found = search(parent, type, matches);
    if (found == null) throw new AssertionError("No matching " + type.getSimpleName());
    return found;
  }

  private static <T extends Component> T search(
      Container parent, Class<T> type, Predicate<T> matches) {
    for (Component child : parent.getComponents()) {
      if (type.isInstance(child) && matches.test(type.cast(child))) return type.cast(child);
      if (child instanceof Container container) {
        T found = search(container, type, matches);
        if (found != null) return found;
      }
    }
    return null;
  }

  private static void await(Callable<Boolean> condition) throws Exception {
    long deadline = System.nanoTime() + TIMEOUT_MS * 1_000_000;
    while (!onEdt(condition)) {
      assertTrue(System.nanoTime() < deadline, "Timed out waiting for the window");
      Thread.sleep(20);
    }
  }

  private static <T> T onEdt(Callable<T> action) throws Exception {
    if (SwingUtilities.isEventDispatchThread()) return action.call();
    FutureTask<T> task = new FutureTask<>(action);
    SwingUtilities.invokeLater(task);
    return task.get();
  }
}

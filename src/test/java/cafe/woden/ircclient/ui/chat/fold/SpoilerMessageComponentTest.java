package cafe.woden.ircclient.ui.chat.fold;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cafe.woden.ircclient.ui.settings.SettingsColorSupport;
import cafe.woden.ircclient.ui.util.UiColorKeys;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceAccessMode;
import org.junit.jupiter.api.parallel.ResourceLock;

@ResourceLock(value = "UIManager", mode = ResourceAccessMode.READ_WRITE)
class SpoilerMessageComponentTest {

  private static final String[] SNAPSHOT_KEYS = {
    UiColorKeys.TEXT_PANE_BACKGROUND,
    UiColorKeys.TEXT_PANE_FOREGROUND,
    UiColorKeys.LABEL_FOREGROUND,
    UiColorKeys.LABEL_DISABLED_FOREGROUND
  };

  private static final Color PALE_NICK = new Color(0x9C, 0xC4, 0xFF);
  private static final Color DEEP_NICK = new Color(0x1F, 0x4E, 0x9A);

  private Map<String, Object> snapshot;

  @BeforeEach
  void snapshotUiManager() {
    snapshot = new LinkedHashMap<>();
    for (String key : SNAPSHOT_KEYS) snapshot.put(key, UIManager.get(key));
  }

  @AfterEach
  void restoreUiManager() {
    snapshot.forEach(UIManager::put);
  }

  @Test
  void theRevealHintIsLegibleOnADarkTranscript() throws Exception {
    // Flat Darcula's text pane.
    useTranscriptColours(new Color(0x46, 0x49, 0x4B), new Color(0xDD, 0xDD, 0xDD));

    JLabel pill = onEdt(() -> pillOf(new SpoilerMessageComponent("[12:00]", "grace:")));

    assertHintIsLegible(pill);
  }

  @Test
  void theRevealHintIsLegibleOnALightTranscript() throws Exception {
    useTranscriptColours(Color.WHITE, new Color(0x1D, 0x23, 0x2B));

    JLabel pill = onEdt(() -> pillOf(new SpoilerMessageComponent("[12:00]", "grace:")));

    assertHintIsLegible(pill);
  }

  @Test
  void theHintStaysQuieterThanBodyTextWhereTheThemeHasContrastToSpare() {
    Color fg = new Color(0xF2, 0xF4, 0xF8);
    Color chip = new Color(0x1E, 0x22, 0x28);

    Color hint = SpoilerMessageComponent.hintForeground(fg, chip);

    assertNotEquals(fg, hint);
    assertTrue(
        SettingsColorSupport.contrastRatio(hint, chip)
            >= SpoilerMessageComponent.MIN_HINT_CONTRAST);
    assertTrue(
        SettingsColorSupport.contrastRatio(hint, chip)
            < SettingsColorSupport.contrastRatio(fg, chip));
  }

  @Test
  void aThemeTextColourThatCannotReachTheFloorFallsBackToBlackOrWhite() {
    Color chip = new Color(0x60, 0x60, 0x60);

    Color hint = SpoilerMessageComponent.hintForeground(new Color(0x80, 0x80, 0x80), chip);

    assertTrue(
        SettingsColorSupport.contrastRatio(hint, chip)
            >= SpoilerMessageComponent.MIN_HINT_CONTRAST);
  }

  @Test
  void theChipFollowsALiveThemeSwitch() throws Exception {
    useTranscriptColours(new Color(0x18, 0x1C, 0x22), new Color(0xE4, 0xE8, 0xEF));
    SpoilerMessageComponent component =
        onEdt(() -> new SpoilerMessageComponent("[12:00]", "grace:"));
    Color darkChip = pillOf(component).getBackground();

    useTranscriptColours(Color.WHITE, new Color(0x1D, 0x23, 0x2B));
    onEdt(
        () -> {
          SwingUtilities.updateComponentTreeUI(component);
          return null;
        });

    JLabel pill = pillOf(component);
    assertNotEquals(darkChip, pill.getBackground());
    assertTrue(SettingsColorSupport.relativeLuminance(pill.getBackground()) > 0.7);
    assertHintIsLegible(pill);
  }

  @Test
  void theNickColourFollowsALiveThemeSwitch() throws Exception {
    useTranscriptColours(new Color(0x18, 0x1C, 0x22), new Color(0xE4, 0xE8, 0xEF));
    SpoilerMessageComponent component =
        onEdt(
            () -> {
              SpoilerMessageComponent row = new SpoilerMessageComponent("[12:00]", "grace:");
              row.setFromColorSource(SpoilerMessageComponentTest::nickForCurrentTranscript);
              return row;
            });
    assertEquals(PALE_NICK, labelOf(component, "grace:").getForeground());

    useTranscriptColours(Color.WHITE, new Color(0x1D, 0x23, 0x2B));
    onEdt(
        () -> {
          SwingUtilities.updateComponentTreeUI(component);
          return null;
        });

    assertEquals(DEEP_NICK, labelOf(component, "grace:").getForeground());
  }

  @Test
  void refreshingRecoloursARowThatIsNotOnScreen() throws Exception {
    useTranscriptColours(new Color(0x18, 0x1C, 0x22), new Color(0xE4, 0xE8, 0xEF));
    SpoilerMessageComponent component =
        onEdt(
            () -> {
              SpoilerMessageComponent row = new SpoilerMessageComponent("[12:00]", "grace:");
              row.setFromColorSource(SpoilerMessageComponentTest::nickForCurrentTranscript);
              return row;
            });
    Color darkChip = pillOf(component).getBackground();

    useTranscriptColours(Color.WHITE, new Color(0x1D, 0x23, 0x2B));
    // Off the EDT on purpose: the restyle pass is allowed to call from anywhere.
    component.refreshThemeColors();
    onEdt(() -> null);

    assertEquals(DEEP_NICK, labelOf(component, "grace:").getForeground());
    assertNotEquals(darkChip, pillOf(component).getBackground());
  }

  @Test
  void aSourceWithNoColourLeavesTheNickInTheLabelColour() throws Exception {
    useTranscriptColours(Color.WHITE, new Color(0x1D, 0x23, 0x2B));
    Color labelColour = new Color(0x22, 0x33, 0x44);
    UIManager.put(UiColorKeys.LABEL_FOREGROUND, labelColour);
    Color[] answer = {DEEP_NICK};
    SpoilerMessageComponent component =
        onEdt(
            () -> {
              SpoilerMessageComponent row = new SpoilerMessageComponent("[12:00]", "grace:");
              row.setFromColorSource(() -> answer[0]);
              return row;
            });
    assertEquals(DEEP_NICK, labelOf(component, "grace:").getForeground());

    // Nick colours switched off after the row was written.
    answer[0] = null;
    onEdt(
        () -> {
          component.refreshThemeColors();
          return null;
        });

    assertEquals(labelColour, labelOf(component, "grace:").getForeground());
  }

  @Test
  void theTimestampTakesTheTranscriptTimestampColourAndFollowsItWhenItChanges() throws Exception {
    useTranscriptColours(Color.WHITE, new Color(0x1D, 0x23, 0x2B));
    // What the row used before: far too pale on a light Nimbus transcript.
    UIManager.put(UiColorKeys.LABEL_DISABLED_FOREGROUND, new Color(0xB3, 0xAF, 0xB9));
    Color[] transcriptTimestamp = {new Color(0x6A, 0x63, 0x73)};
    SpoilerMessageComponent component =
        onEdt(
            () -> {
              SpoilerMessageComponent row = new SpoilerMessageComponent("[12:00]", "grace:");
              row.setTimestampColorSource(() -> transcriptTimestamp[0]);
              return row;
            });
    assertEquals(transcriptTimestamp[0], labelOf(component, "[12:00]").getForeground());

    transcriptTimestamp[0] = new Color(0xAA, 0xAA, 0xBA);
    onEdt(
        () -> {
          component.refreshThemeColors();
          return null;
        });

    assertEquals(new Color(0xAA, 0xAA, 0xBA), labelOf(component, "[12:00]").getForeground());
  }

  @Test
  void aRowWithNoTimestampSourceKeepsTheDisabledLabelColour() throws Exception {
    useTranscriptColours(Color.WHITE, new Color(0x1D, 0x23, 0x2B));
    Color disabled = new Color(0x70, 0x70, 0x70);
    UIManager.put(UiColorKeys.LABEL_DISABLED_FOREGROUND, disabled);

    SpoilerMessageComponent component =
        onEdt(() -> new SpoilerMessageComponent("[12:00]", "grace:"));

    assertEquals(disabled, labelOf(component, "[12:00]").getForeground());
  }

  /** Stands in for the nick colour service: pale on a dark transcript, deep on a light one. */
  private static Color nickForCurrentTranscript() {
    Color background = UIManager.getColor(UiColorKeys.TEXT_PANE_BACKGROUND);
    return SettingsColorSupport.relativeLuminance(background) < 0.5 ? PALE_NICK : DEEP_NICK;
  }

  private static JLabel labelOf(Container root, String text) {
    JLabel label = findLabel(root, text);
    assertNotNull(label);
    return label;
  }

  private static JLabel findLabel(Container root, String text) {
    for (Component child : root.getComponents()) {
      if (child instanceof JLabel label && text.equals(label.getText())) return label;
      if (child instanceof Container nested) {
        JLabel found = findLabel(nested, text);
        if (found != null) return found;
      }
    }
    return null;
  }

  private static void assertHintIsLegible(JLabel pill) {
    double contrast =
        SettingsColorSupport.contrastRatio(pill.getForeground(), pill.getBackground());
    assertTrue(
        contrast >= SpoilerMessageComponent.MIN_HINT_CONTRAST,
        pill.getForeground() + " on " + pill.getBackground() + " is " + contrast);
  }

  private static void useTranscriptColours(Color background, Color foreground) {
    UIManager.put(UiColorKeys.TEXT_PANE_BACKGROUND, background);
    UIManager.put(UiColorKeys.TEXT_PANE_FOREGROUND, foreground);
    UIManager.put(UiColorKeys.LABEL_DISABLED_FOREGROUND, null);
  }

  /** The chip is the only opaque label in the row. */
  private static JLabel pillOf(Container root) {
    JLabel pill = findOpaqueLabel(root);
    assertNotNull(pill);
    return pill;
  }

  private static JLabel findOpaqueLabel(Container root) {
    for (Component child : root.getComponents()) {
      if (child instanceof JLabel label && label.isOpaque()) return label;
      if (child instanceof Container nested) {
        JLabel found = findOpaqueLabel(nested);
        if (found != null) return found;
      }
    }
    return null;
  }

  private static <T> T onEdt(java.util.concurrent.Callable<T> task) throws Exception {
    java.util.concurrent.FutureTask<T> future = new java.util.concurrent.FutureTask<>(task);
    SwingUtilities.invokeAndWait(future);
    return future.get();
  }
}

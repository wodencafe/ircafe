package cafe.woden.ircclient.ui.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cafe.woden.ircclient.ui.settings.theme.ChatThemeSettings;
import cafe.woden.ircclient.ui.settings.theme.ChatThemeSettingsBus;
import cafe.woden.ircclient.ui.settings.theme.ChatThemeSettingsTestFixtures;
import cafe.woden.ircclient.ui.util.UiColorKeys;
import java.awt.Color;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.UIManager;
import javax.swing.text.AttributeSet;
import javax.swing.text.StyleConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceAccessMode;
import org.junit.jupiter.api.parallel.ResourceLock;

@ResourceLock(value = "UIManager", mode = ResourceAccessMode.READ_WRITE)
class ChatStylesContrastTest {

  private static final String[] SNAPSHOT_KEYS = {
    UiColorKeys.TEXT_PANE_BACKGROUND,
    UiColorKeys.TEXT_PANE_FOREGROUND,
    UiColorKeys.LABEL_FOREGROUND,
    UiColorKeys.LABEL_DISABLED_FOREGROUND,
    UiColorKeys.COMPONENT_LINK_COLOR,
    UiColorKeys.TEXT_PANE_SELECTION_BACKGROUND,
    UiColorKeys.COMPONENT_WARNING_COLOR,
    UiColorKeys.COMPONENT_WARNING_BORDER_COLOR,
    UiColorKeys.COMPONENT_WARNING_FOCUSED_BORDER_COLOR,
    UiColorKeys.COMPONENT_ERROR_COLOR,
    UiColorKeys.COMPONENT_ERROR_BORDER_COLOR,
    UiColorKeys.COMPONENT_ERROR_FOCUSED_BORDER_COLOR
  };

  private Map<String, Object> snapshot;

  @BeforeEach
  void snapshotUiManager() {
    snapshot = new LinkedHashMap<>();
    for (String key : SNAPSHOT_KEYS) {
      snapshot.put(key, UIManager.get(key));
    }
  }

  @AfterEach
  void restoreUiManager() {
    if (snapshot == null) return;
    snapshot.forEach(UIManager::put);
  }

  @Test
  void lightThemesUseDarkReadableTranscriptText() {
    Color bg = new Color(0xFA, 0xFB, 0xFD);
    UIManager.put(UiColorKeys.TEXT_PANE_BACKGROUND, bg);
    UIManager.put(UiColorKeys.TEXT_PANE_FOREGROUND, new Color(0xEA, 0xED, 0xF2));
    UIManager.put(UiColorKeys.LABEL_FOREGROUND, new Color(0x26, 0x2D, 0x36));
    UIManager.put(UiColorKeys.LABEL_DISABLED_FOREGROUND, new Color(0xD9, 0xDE, 0xE6));
    UIManager.put(UiColorKeys.COMPONENT_LINK_COLOR, new Color(0xBE, 0xCF, 0xF5));

    ChatStyles styles = new ChatStyles(null);

    Color message = fg(styles.message());
    assertNotNull(message);
    assertTrue(relativeLuminance(message) < relativeLuminance(bg));
    assertTrue(contrastRatio(message, bg) >= 4.5);

    Color timestamp = fg(styles.timestamp());
    assertNotNull(timestamp);
    assertTrue(relativeLuminance(timestamp) < relativeLuminance(bg));
    assertTrue(contrastRatio(timestamp, bg) >= ChatStyles.TIMESTAMP_MIN_CONTRAST);
  }

  @Test
  void timestampsMeetTheTextFloorOnFlatDarculaButStayQuieterThanMessages() {
    Color bg = useFlatDarcula();

    ChatStyles styles = new ChatStyles(null);

    Color timestamp = fg(styles.timestamp());
    double contrast = contrastRatio(timestamp, bg);
    assertTrue(contrast >= ChatStyles.TIMESTAMP_MIN_CONTRAST, timestamp + " is " + contrast);
    assertTrue(contrast < contrastRatio(fg(styles.message()), bg), timestamp + " is " + contrast);
    // Lifted only as far as the floor needs, and still a neutral grey.
    assertTrue(contrast < ChatStyles.TIMESTAMP_MIN_CONTRAST + 0.5, timestamp + " is " + contrast);
    assertEquals(timestamp.getRed(), timestamp.getBlue());
  }

  @Test
  void theSoftPresetCannotTakeTimestampsBelowTheFloor() {
    Color bg = useFlatDarcula();
    ChatThemeSettingsBus bus = new ChatThemeSettingsBus(null);
    bus.set(ChatThemeSettingsTestFixtures.builder().preset(ChatThemeSettings.Preset.SOFT).build());

    ChatStyles styles = new ChatStyles(bus);

    Color timestamp = fg(styles.timestamp());
    assertTrue(contrastRatio(timestamp, bg) >= ChatStyles.TIMESTAMP_MIN_CONTRAST, "" + timestamp);
  }

  @Test
  void aCustomTimestampColourIsKeptWhenReadableAndLiftedWhenNot() {
    Color bg = useFlatDarcula();
    ChatThemeSettingsBus bus = new ChatThemeSettingsBus(null);

    bus.set(ChatThemeSettingsTestFixtures.builder().timestampColor("#C8D2E0").build());
    assertEquals(new Color(0xC8, 0xD2, 0xE0), fg(new ChatStyles(bus).timestamp()));

    bus.set(ChatThemeSettingsTestFixtures.builder().timestampColor("#6F7A8C").build());
    Color lifted = fg(new ChatStyles(bus).timestamp());
    assertTrue(contrastRatio(lifted, bg) >= ChatStyles.TIMESTAMP_MIN_CONTRAST, "" + lifted);
    // Still the bluish grey that was asked for, only lighter.
    assertTrue(lifted.getBlue() > lifted.getRed(), "" + lifted);
  }

  /** Flat Darcula's transcript colours; returns the text pane background. */
  private static Color useFlatDarcula() {
    Color bg = new Color(0x46, 0x49, 0x4B);
    UIManager.put(UiColorKeys.TEXT_PANE_BACKGROUND, bg);
    UIManager.put(UiColorKeys.TEXT_PANE_FOREGROUND, new Color(0xDD, 0xDD, 0xDD));
    UIManager.put(UiColorKeys.LABEL_FOREGROUND, new Color(0xDD, 0xDD, 0xDD));
    UIManager.put(UiColorKeys.LABEL_DISABLED_FOREGROUND, new Color(0x99, 0x99, 0x99));
    return bg;
  }

  @Test
  void darkThemesUseLightReadableTranscriptText() {
    Color bg = new Color(0x17, 0x1B, 0x21);
    UIManager.put(UiColorKeys.TEXT_PANE_BACKGROUND, bg);
    UIManager.put(UiColorKeys.TEXT_PANE_FOREGROUND, new Color(0x1D, 0x22, 0x2A));
    UIManager.put(UiColorKeys.LABEL_FOREGROUND, new Color(0x2A, 0x31, 0x3B));
    UIManager.put(UiColorKeys.LABEL_DISABLED_FOREGROUND, new Color(0x2F, 0x36, 0x41));
    UIManager.put(UiColorKeys.COMPONENT_LINK_COLOR, new Color(0x29, 0x42, 0x70));

    ChatStyles styles = new ChatStyles(null);

    Color message = fg(styles.message());
    assertNotNull(message);
    assertTrue(relativeLuminance(message) > relativeLuminance(bg));
    assertTrue(contrastRatio(message, bg) >= 4.5);

    Color status = fg(styles.status());
    assertNotNull(status);
    assertTrue(relativeLuminance(status) > relativeLuminance(bg));
    assertTrue(contrastRatio(status, bg) >= 2.6);
  }

  @Test
  void noticeAndErrorLinesMeetTheBodyTextFloorOnADarkTheme() {
    // Flat Darcula: the text pane is a mid grey, and the theme's own reds and ambers are dark.
    Color bg = new Color(0x46, 0x49, 0x4B);
    UIManager.put(UiColorKeys.TEXT_PANE_BACKGROUND, bg);
    UIManager.put(UiColorKeys.TEXT_PANE_FOREGROUND, new Color(0xDD, 0xDD, 0xDD));
    UIManager.put(UiColorKeys.LABEL_FOREGROUND, new Color(0xDD, 0xDD, 0xDD));
    UIManager.put(UiColorKeys.LABEL_DISABLED_FOREGROUND, new Color(0x99, 0x99, 0x99));
    UIManager.put(UiColorKeys.COMPONENT_WARNING_BORDER_COLOR, new Color(0x6C, 0x54, 0x2C));
    UIManager.put(UiColorKeys.COMPONENT_WARNING_FOCUSED_BORDER_COLOR, new Color(0xAC, 0x79, 0x20));
    UIManager.put(UiColorKeys.COMPONENT_ERROR_BORDER_COLOR, new Color(0x72, 0x55, 0x55));
    UIManager.put(UiColorKeys.COMPONENT_ERROR_FOCUSED_BORDER_COLOR, new Color(0x8B, 0x3C, 0x3C));

    ChatStyles styles = new ChatStyles(null);

    Color notice = fg(styles.noticeMessage());
    Color error = fg(styles.error());
    assertEquals(notice, fg(styles.noticeFrom()));
    assertTrue(contrastRatio(notice, bg) >= ChatStyles.TINTED_LINE_MIN_CONTRAST, "" + notice);
    assertTrue(contrastRatio(error, bg) >= ChatStyles.TINTED_LINE_MIN_CONTRAST, "" + error);
    // Still recognisably amber and red, not the greyed border tone lifted to near-white.
    assertTrue(notice.getRed() - notice.getBlue() >= 60, "" + notice);
    assertTrue(error.getRed() - error.getGreen() >= 30, "" + error);
  }

  @Test
  void noticeAndErrorLinesMeetTheBodyTextFloorOnALightTheme() {
    Color bg = Color.WHITE;
    UIManager.put(UiColorKeys.TEXT_PANE_BACKGROUND, bg);
    UIManager.put(UiColorKeys.TEXT_PANE_FOREGROUND, Color.BLACK);
    UIManager.put(UiColorKeys.LABEL_FOREGROUND, Color.BLACK);
    UIManager.put(UiColorKeys.LABEL_DISABLED_FOREGROUND, new Color(0x66, 0x66, 0x66));
    UIManager.put(UiColorKeys.COMPONENT_WARNING_FOCUSED_BORDER_COLOR, new Color(0xE2, 0xA5, 0x3A));
    UIManager.put(UiColorKeys.COMPONENT_ERROR_FOCUSED_BORDER_COLOR, new Color(0xE5, 0x3E, 0x4D));

    ChatStyles styles = new ChatStyles(null);

    Color notice = fg(styles.noticeMessage());
    Color error = fg(styles.error());
    assertTrue(contrastRatio(notice, bg) >= ChatStyles.TINTED_LINE_MIN_CONTRAST, "" + notice);
    assertTrue(contrastRatio(error, bg) >= ChatStyles.TINTED_LINE_MIN_CONTRAST, "" + error);
    assertTrue(notice.getRed() > notice.getBlue(), "" + notice);
    assertTrue(error.getRed() > error.getGreen(), "" + error);
  }

  @Test
  void messageTypeOverridesApplyToTranscriptStyles() {
    UIManager.put(UiColorKeys.TEXT_PANE_BACKGROUND, Color.WHITE);
    UIManager.put(UiColorKeys.TEXT_PANE_FOREGROUND, Color.BLACK);
    UIManager.put(UiColorKeys.LABEL_FOREGROUND, Color.BLACK);
    UIManager.put(UiColorKeys.LABEL_DISABLED_FOREGROUND, new Color(0x66, 0x66, 0x66));

    ChatThemeSettingsBus bus = new ChatThemeSettingsBus(null);
    bus.set(
        ChatThemeSettingsTestFixtures.builder()
            .systemColor("#223344")
            .messageColor("#112233")
            .noticeColor("#334455")
            .actionColor("#445566")
            .errorColor("#556677")
            .presenceColor("#667788")
            .build());

    ChatStyles styles = new ChatStyles(bus);

    assertEquals(new Color(0x11, 0x22, 0x33), fg(styles.message()));
    assertEquals(new Color(0x22, 0x33, 0x44), fg(styles.status()));
    assertEquals(new Color(0x33, 0x44, 0x55), fg(styles.noticeMessage()));
    assertEquals(new Color(0x44, 0x55, 0x66), fg(styles.actionMessage()));
    assertEquals(new Color(0x55, 0x66, 0x77), fg(styles.error()));
    assertEquals(new Color(0x66, 0x77, 0x88), fg(styles.presence()));
  }

  @Test
  void ordinaryTranscriptStylesKeepSurfaceBackgroundWithoutPaintingCharacterRuns() {
    Color bg = new Color(0x17, 0x1B, 0x21);
    UIManager.put(UiColorKeys.TEXT_PANE_BACKGROUND, bg);
    UIManager.put(UiColorKeys.TEXT_PANE_FOREGROUND, new Color(0xE3, 0xE8, 0xEF));
    UIManager.put(UiColorKeys.LABEL_FOREGROUND, new Color(0xE3, 0xE8, 0xEF));
    UIManager.put(UiColorKeys.LABEL_DISABLED_FOREGROUND, new Color(0x97, 0xA1, 0xB3));

    ChatStyles styles = new ChatStyles(null);

    assertFalse(styles.message().isDefined(StyleConstants.Background));
    assertFalse(styles.timestamp().isDefined(StyleConstants.Background));
    assertEquals(bg, ChatStyles.textSurfaceBackground(styles.message()));
    assertEquals(bg, ChatStyles.textSurfaceBackground(styles.timestamp()));
    assertTrue(styles.mention().isDefined(StyleConstants.Background));
  }

  private static Color fg(AttributeSet attrs) {
    return StyleConstants.getForeground(attrs);
  }

  private static double contrastRatio(Color fg, Color bg) {
    if (fg == null || bg == null) return 0.0;

    double l1 = relativeLuminance(fg);
    double l2 = relativeLuminance(bg);
    if (l1 < l2) {
      double t = l1;
      l1 = l2;
      l2 = t;
    }
    return (l1 + 0.05) / (l2 + 0.05);
  }

  private static double relativeLuminance(Color c) {
    double r = srgbToLinear(c.getRed());
    double g = srgbToLinear(c.getGreen());
    double b = srgbToLinear(c.getBlue());
    return (0.2126 * r) + (0.7152 * g) + (0.0722 * b);
  }

  private static double srgbToLinear(int channel) {
    double v = channel / 255.0;
    return (v <= 0.04045) ? (v / 12.92) : Math.pow((v + 0.055) / 1.055, 2.4);
  }
}

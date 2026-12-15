package cafe.woden.ircclient.ui.settings.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cafe.woden.ircclient.ui.settings.theme.ThemeSelectionDialog.PreviewPalette;
import java.awt.Color;
import org.junit.jupiter.api.Test;

class ThemeSelectionPreviewPaletteTest {

  private static final Color COBALT = new Color(0x2D, 0x6B, 0xFF);

  @Test
  void accentColouredLinesAreReadableOnFlatDarcula() {
    Color textBg = new Color(0x46, 0x49, 0x4B);
    Color selection = new Color(0x34, 0x57, 0xAA);

    PreviewPalette palette =
        PreviewPalette.of(textBg, new Color(0xDD, 0xDD, 0xDD), COBALT, selection, Color.WHITE);

    assertText(palette.nick(), textBg);
    assertText(palette.self(), textBg);
    assertText(palette.invite(), textBg);
    assertText(palette.system(), textBg);
    assertTimestamp(palette.muted(), textBg);
    assertEquals(selection, palette.highlightBg());
    assertText(palette.highlightFg(), selection);
    assertText(palette.highlightNick(), selection);
    assertTimestamp(palette.highlightMuted(), selection);
  }

  @Test
  void accentColouredLinesAreReadableOnALightTheme() {
    Color textBg = Color.WHITE;
    Color accent = new Color(0x8F, 0xC1, 0xFF);

    PreviewPalette palette =
        PreviewPalette.of(textBg, new Color(0x1D, 0x23, 0x2B), accent, null, null);

    assertText(palette.nick(), textBg);
    assertText(palette.self(), textBg);
    assertText(palette.invite(), textBg);
    assertText(palette.highlightFg(), palette.highlightBg());
    assertText(palette.highlightNick(), palette.highlightBg());
    assertTimestamp(palette.highlightMuted(), palette.highlightBg());
  }

  @Test
  void anAccentThatAlreadyReadsAsTextIsUsedUnchanged() {
    Color textBg = new Color(0x18, 0x1C, 0x22);
    Color accent = new Color(0x86, 0xB8, 0xFF);

    PreviewPalette palette =
        PreviewPalette.of(textBg, new Color(0xE4, 0xE8, 0xEF), accent, null, null);

    assertEquals(accent, palette.invite());
  }

  private static void assertText(Color fg, Color bg) {
    double contrast = ThemeColorUtils.contrastRatio(fg, bg);
    assertTrue(contrast >= PreviewPalette.MIN_TEXT_CONTRAST, fg + " on " + bg + " is " + contrast);
  }

  private static void assertTimestamp(Color fg, Color bg) {
    double contrast = ThemeColorUtils.contrastRatio(fg, bg);
    assertTrue(
        contrast >= PreviewPalette.MIN_TIMESTAMP_CONTRAST, fg + " on " + bg + " is " + contrast);
  }
}

package cafe.woden.ircclient.ui.chat.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cafe.woden.ircclient.ui.chat.ChatStyles;
import cafe.woden.ircclient.ui.chat.transcript.style.ChatTranscriptColorSupport;
import java.awt.Color;
import java.util.List;
import javax.swing.text.AttributeSet;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import org.junit.jupiter.api.Test;

class IrcFormattingTest {

  @Test
  void plainTextDoesNotPaintBaseSurfaceBackground() {
    Color surface = new Color(0x18, 0x1C, 0x22);

    AttributeSet attrs = singleSpan("hello", baseAttrs(new Color(0xE4, 0xE8, 0xEF), surface));

    assertFalse(attrs.isDefined(StyleConstants.Background));
    assertEquals(surface, attrs.getAttribute(ChatStyles.ATTR_TEXT_SURFACE_BG));
  }

  @Test
  void explicitIrcBackgroundStillPaintsCharacterBackground() {
    AttributeSet attrs =
        singleSpan("\u000303,04hello", baseAttrs(new Color(0xE4, 0xE8, 0xEF), Color.BLACK));

    assertEquals(IrcFormatting.colorForCode(3), StyleConstants.getForeground(attrs));
    assertTrue(attrs.isDefined(StyleConstants.Background));
    assertEquals(IrcFormatting.colorForCode(4), ChatStyles.definedBackground(attrs));
  }

  @Test
  void reverseVideoUsesSurfaceBackgroundAsForegroundWithoutBasePaint() {
    Color foreground = new Color(0xE4, 0xE8, 0xEF);
    Color surface = new Color(0x18, 0x1C, 0x22);

    AttributeSet attrs = singleSpan("\u0016hello", baseAttrs(foreground, surface));

    assertEquals(surface, StyleConstants.getForeground(attrs));
    assertEquals(foreground, ChatStyles.definedBackground(attrs));
  }

  @Test
  void darkPaletteColoursAreLiftedUntilReadableOnADarkSurface() {
    Color surface = new Color(0x46, 0x49, 0x4B);
    AttributeSet base = baseAttrs(new Color(0xDD, 0xDD, 0xDD), surface);

    for (int code : new int[] {1, 2, 4, 5, 6, 12, 14}) {
      Color painted = StyleConstants.getForeground(singleSpan(coloured(code) + "text", base));

      assertTrue(
          ChatTranscriptColorSupport.contrastRatio(painted, surface)
              >= IrcFormatting.MIN_TEXT_CONTRAST,
          "code " + code + " painted as " + painted);
    }
  }

  @Test
  void brightPaletteColoursAreDarkenedUntilReadableOnALightSurface() {
    Color surface = Color.WHITE;
    AttributeSet base = baseAttrs(new Color(0x1D, 0x23, 0x2B), surface);

    for (int code : new int[] {0, 8, 9, 11, 13, 15}) {
      Color painted = StyleConstants.getForeground(singleSpan(coloured(code) + "text", base));

      assertTrue(
          ChatTranscriptColorSupport.contrastRatio(painted, surface)
              >= IrcFormatting.MIN_TEXT_CONTRAST,
          "code " + code + " painted as " + painted);
    }
  }

  @Test
  void aColourThatIsAlreadyReadableIsPaintedExactlyAsSent() {
    AttributeSet dark = baseAttrs(new Color(0xDD, 0xDD, 0xDD), new Color(0x46, 0x49, 0x4B));
    AttributeSet light = baseAttrs(new Color(0x1D, 0x23, 0x2B), Color.WHITE);

    assertEquals(
        IrcFormatting.colorForCode(8),
        StyleConstants.getForeground(singleSpan(coloured(8) + "text", dark)));
    assertEquals(
        IrcFormatting.colorForCode(2),
        StyleConstants.getForeground(singleSpan(coloured(2) + "text", light)));
  }

  @Test
  void liftedColoursKeepTheirHueAndStayDistinctFromTheirBrightTwin() {
    AttributeSet base = baseAttrs(new Color(0xDD, 0xDD, 0xDD), new Color(0x46, 0x49, 0x4B));

    Color navy = StyleConstants.getForeground(singleSpan(coloured(2) + "text", base));
    Color blue = StyleConstants.getForeground(singleSpan(coloured(12) + "text", base));
    Color maroon = StyleConstants.getForeground(singleSpan(coloured(5) + "text", base));
    Color red = StyleConstants.getForeground(singleSpan(coloured(4) + "text", base));

    assertTrue(navy.getBlue() > navy.getRed() && navy.getBlue() > navy.getGreen(), "" + navy);
    assertTrue(red.getRed() > red.getGreen() && red.getRed() > red.getBlue(), "" + red);
    assertNotEquals(navy, blue);
    assertNotEquals(maroon, red);
  }

  @Test
  void aPairingTheSenderChoseIsLeftAloneSoSpoilersStayHidden() {
    AttributeSet attrs =
        singleSpan(
            "\u000301,01spoiler",
            baseAttrs(new Color(0xDD, 0xDD, 0xDD), new Color(0x46, 0x49, 0x4B)));

    assertEquals(Color.BLACK, StyleConstants.getForeground(attrs));
    assertEquals(Color.BLACK, ChatStyles.definedBackground(attrs));
  }

  @Test
  void reversedColouredTextStaysReadableOnItsColouredBackground() {
    Color surface = new Color(0x46, 0x49, 0x4B);

    AttributeSet attrs =
        singleSpan("\u000304\u0016text", baseAttrs(new Color(0xDD, 0xDD, 0xDD), surface));

    Color background = ChatStyles.definedBackground(attrs);
    assertEquals(IrcFormatting.colorForCode(4), background);
    assertTrue(
        ChatTranscriptColorSupport.contrastRatio(StyleConstants.getForeground(attrs), background)
            >= IrcFormatting.MIN_TEXT_CONTRAST);
  }

  @Test
  void aColouredWordOnAHighlightedLineIsReadableAgainstTheHighlight() {
    SimpleAttributeSet base = new SimpleAttributeSet();
    StyleConstants.setForeground(base, Color.BLACK);
    StyleConstants.setBackground(base, Color.YELLOW);
    base.addAttribute(ChatStyles.ATTR_TEXT_SURFACE_BG, Color.WHITE);

    AttributeSet attrs = singleSpan(coloured(4) + "text", base);

    assertEquals(Color.YELLOW, ChatStyles.definedBackground(attrs));
    assertTrue(
        ChatTranscriptColorSupport.contrastRatio(StyleConstants.getForeground(attrs), Color.YELLOW)
            >= IrcFormatting.MIN_TEXT_CONTRAST);
  }

  private static String coloured(int code) {
    return String.format("\u0003%02d", code);
  }

  private static AttributeSet singleSpan(String text, AttributeSet base) {
    List<IrcFormatting.Span> spans = IrcFormatting.parse(text, base);
    assertEquals(1, spans.size());
    return spans.getFirst().style();
  }

  private static AttributeSet baseAttrs(Color foreground, Color surface) {
    SimpleAttributeSet attrs = new SimpleAttributeSet();
    StyleConstants.setForeground(attrs, foreground);
    attrs.addAttribute(ChatStyles.ATTR_TEXT_SURFACE_BG, surface);
    return attrs;
  }
}

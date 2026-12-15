package cafe.woden.ircclient.ui.settings.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Color;
import org.junit.jupiter.api.Test;

class ThemeColorUtilsHueTest {

  @Test
  void keepsTheHueOfOneColourAndTheBrightnessOfTheOther() {
    Color orange = new Color(0xC2, 0x8B, 0x4A);
    Color[] hues = {
      new Color(0x2F, 0x69, 0xB3), // blue
      new Color(0x6B, 0x4F, 0xA8), // violet
      new Color(0x3E, 0x7D, 0x49), // green
      new Color(0xB1, 0x46, 0x86), // magenta
      new Color(0xB7, 0x86, 0x24) // amber
    };
    for (Color hue : hues) {
      Color result = ThemeColorUtils.withHueOf(hue, orange);

      assertEquals(hueOf(hue), hueOf(result), 0.01, "hue of " + result);
      assertEquals(
          ThemeColorUtils.relativeLuminance(orange),
          ThemeColorUtils.relativeLuminance(result),
          0.02,
          "luminance of " + result);
    }
  }

  @Test
  void missingColoursLeaveTheOriginalAlone() {
    Color orange = new Color(0xC2, 0x8B, 0x4A);
    assertEquals(orange, ThemeColorUtils.withHueOf(null, orange));
  }

  private static float hueOf(Color c) {
    return Color.RGBtoHSB(c.getRed(), c.getGreen(), c.getBlue(), null)[0];
  }
}

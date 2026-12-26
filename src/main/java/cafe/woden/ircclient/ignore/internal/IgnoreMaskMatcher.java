package cafe.woden.ircclient.ignore.internal;

import cafe.woden.ircclient.ignore.api.IgnoreMaskNormalizer;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public final class IgnoreMaskMatcher {

  private IgnoreMaskMatcher() {}

  /** See {@link IgnoreMaskNormalizer#isUsefulHostmask(String)}. */
  public static boolean isUsefulHostmask(String hostmask) {
    return IgnoreMaskNormalizer.isUsefulHostmask(hostmask);
  }

  public static boolean hostmaskTargetedByAny(List<String> masks, String hostmask) {
    if (masks == null || masks.isEmpty()) return false;
    String hm = Objects.toString(hostmask, "").trim();
    if (hm.isEmpty()) return false;

    for (String m : masks) {
      if (m == null || m.isBlank()) continue;
      if (globMatchIgnoreMask(m, hm)) return true;
    }
    return false;
  }

  /**
   * Match a nick against any ignore mask.
   *
   * <p>We treat masks as hostmask patterns; for nick matching we only look at the nick glob before
   * the '!'. Host-only patterns like "*!ident@host" are ignored here so we don't accidentally mark
   * everyone.
   */
  public static boolean nickTargetedByAny(List<String> masks, String nick) {
    if (masks == null || masks.isEmpty()) return false;
    String n = Objects.toString(nick, "").trim();
    if (n.isEmpty()) return false;

    for (String m : masks) {
      if (m == null || m.isBlank()) continue;
      int bang = m.indexOf('!');
      if (bang <= 0) continue;
      String nickGlob = m.substring(0, bang).trim();
      if (nickGlob.isEmpty()) continue;

      // Avoid matching everyone for host-only patterns like "*!*@host".
      if (nickGlob.chars().allMatch(ch -> ch == '*' || ch == '?')) continue;

      if (globMatches(nickGlob, n)) return true;
    }
    return false;
  }

  public static boolean globMatches(String glob, String text) {
    String ptn = Objects.toString(glob, "").trim().toLowerCase(Locale.ROOT);
    String txt = Objects.toString(text, "").trim().toLowerCase(Locale.ROOT);
    if (ptn.isEmpty() || txt.isEmpty()) return false;

    int p = 0;
    int t = 0;
    int starIdx = -1;
    int match = 0;

    while (t < txt.length()) {
      if (p < ptn.length() && (ptn.charAt(p) == '?' || ptn.charAt(p) == txt.charAt(t))) {
        p++;
        t++;
      } else if (p < ptn.length() && ptn.charAt(p) == '*') {
        starIdx = p;
        match = t;
        p++;
      } else if (starIdx != -1) {
        p = starIdx + 1;
        match++;
        t = match;
      } else {
        return false;
      }
    }

    while (p < ptn.length() && ptn.charAt(p) == '*') p++;
    return p == ptn.length();
  }

  public static boolean globMatchIgnoreMask(String pattern, String text) {
    return globMatches(pattern, text);
  }
}

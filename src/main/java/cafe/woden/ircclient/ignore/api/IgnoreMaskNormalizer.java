package cafe.woden.ircclient.ignore.api;

import java.util.Objects;

/** Shared normalization and checks for the nick/mask inputs that ignore rules work with. */
public final class IgnoreMaskNormalizer {

  private IgnoreMaskNormalizer() {}

  /**
   * Normalize a user-provided ignore input to a hostmask pattern.
   *
   * <p>Accepts full masks, ident@host patterns, host-only patterns, or nick patterns.
   */
  public static String normalizeMaskOrNickToHostmask(String rawMaskOrNick) {
    String s = Objects.toString(rawMaskOrNick, "").trim();
    // no internal whitespace in masks
    s = s.replaceAll("\\s+", "");
    if (s.isEmpty()) return "";

    // Full hostmask/pattern already.
    if (s.indexOf('!') >= 0 && s.indexOf('@') >= 0) {
      return s;
    }

    // Something@host (maybe ident@host or *@host).
    if (s.indexOf('@') >= 0) {
      // If it already has a leading "*!" prefix, keep it.
      if (s.startsWith("*!")) return s;
      // If it starts with "!" (rare), prefix nick wildcard.
      if (s.startsWith("!")) return "*" + s;
      return "*!" + s;
    }

    // Host-only
    if (looksLikeHost(s)) {
      return "*!*@" + s;
    }

    // Otherwise treat as nick.
    return s + "!*@*";
  }

  /**
   * True if the hostmask resembles a real "nick!ident@host" (with non-trivial ident/host).
   *
   * <p>We treat "*!*@*"-ish values as not useful.
   */
  public static boolean isUsefulHostmask(String hostmask) {
    String hm = Objects.toString(hostmask, "").trim();
    if (hm.isEmpty()) return false;

    int bang = hm.indexOf('!');
    int at = hm.indexOf('@');
    if (bang <= 0 || at <= bang + 1 || at >= hm.length() - 1) return false;

    String ident = hm.substring(bang + 1, at).trim();
    String host = hm.substring(at + 1).trim();

    boolean identUnknown = ident.isEmpty() || "*".equals(ident);
    boolean hostUnknown = host.isEmpty() || "*".equals(host);
    return !(identUnknown && hostUnknown);
  }

  private static boolean looksLikeHost(String s) {
    String lower = s.toLowerCase(java.util.Locale.ROOT);
    return lower.contains(".") || lower.contains(":") || lower.endsWith("/");
  }
}

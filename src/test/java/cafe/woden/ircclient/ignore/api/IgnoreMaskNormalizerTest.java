package cafe.woden.ircclient.ignore.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class IgnoreMaskNormalizerTest {

  @Test
  void normalizeReturnsEmptyForBlankInput() {
    assertEquals("", IgnoreMaskNormalizer.normalizeMaskOrNickToHostmask("  "));
  }

  @Test
  void normalizePreservesFullHostmaskPattern() {
    assertEquals(
        "nick!ident@host", IgnoreMaskNormalizer.normalizeMaskOrNickToHostmask("nick!ident@host"));
  }

  @Test
  void normalizePrefixesUserAtHostWithNickWildcard() {
    assertEquals("*!ident@host", IgnoreMaskNormalizer.normalizeMaskOrNickToHostmask("ident@host"));
    assertEquals(
        "*!ident@host", IgnoreMaskNormalizer.normalizeMaskOrNickToHostmask("*!ident@host"));
  }

  @Test
  void normalizeHandlesBangPrefixedAtHostInput() {
    assertEquals("!ident@host", IgnoreMaskNormalizer.normalizeMaskOrNickToHostmask("!ident@host"));
  }

  @Test
  void normalizeTreatsHostLikeInputAsWildcardHostmask() {
    assertEquals("*!*@bad.host", IgnoreMaskNormalizer.normalizeMaskOrNickToHostmask("bad.host"));
    assertEquals(
        "*!*@2001:db8::1", IgnoreMaskNormalizer.normalizeMaskOrNickToHostmask("2001:db8::1"));
    assertEquals("*!*@gateway/", IgnoreMaskNormalizer.normalizeMaskOrNickToHostmask("gateway/"));
  }

  @Test
  void normalizeTreatsRemainingInputAsNickAndStripsWhitespace() {
    assertEquals("BadNick!*@*", IgnoreMaskNormalizer.normalizeMaskOrNickToHostmask(" Bad Nick "));
  }

  @Test
  void aHostmaskIsUsefulOnlyWhenItNamesAnIdentOrAHost() {
    assertTrue(IgnoreMaskNormalizer.isUsefulHostmask("alice!user@example.org"));
    assertTrue(IgnoreMaskNormalizer.isUsefulHostmask("alice!*@example.org"));
    assertTrue(IgnoreMaskNormalizer.isUsefulHostmask("alice!user@*"));

    assertFalse(IgnoreMaskNormalizer.isUsefulHostmask("alice!*@*"));
    assertFalse(IgnoreMaskNormalizer.isUsefulHostmask("alice"));
    assertFalse(IgnoreMaskNormalizer.isUsefulHostmask("!user@example.org"));
    assertFalse(IgnoreMaskNormalizer.isUsefulHostmask(""));
    assertFalse(IgnoreMaskNormalizer.isUsefulHostmask(null));
  }
}

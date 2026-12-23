package cafe.woden.ircclient.config.api;

import java.util.List;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Stores spellcheck and TAB-completion tuning preferences. */
@SecondaryPort
@ApplicationLayer
public interface SpellcheckRuntimeConfigPort {
  void rememberSpellcheckEnabled(boolean enabled);

  void rememberSpellcheckUnderlineEnabled(boolean enabled);

  void rememberSpellcheckSuggestOnTabEnabled(boolean enabled);

  void rememberSpellcheckHoverSuggestionsEnabled(boolean enabled);

  void rememberSpellcheckCompletionPreset(String preset);

  void rememberSpellcheckCustomMinPrefixCompletionTokenLength(int value);

  void rememberSpellcheckCustomMaxPrefixCompletionExtraChars(int value);

  void rememberSpellcheckCustomMaxPrefixLexiconCandidates(int value);

  void rememberSpellcheckCustomPrefixCompletionBonusScore(int value);

  void rememberSpellcheckCustomSourceOrderWeight(int value);

  void rememberSpellcheckLanguageTag(String languageTag);

  void rememberSpellcheckCustomDictionary(List<String> words);
}

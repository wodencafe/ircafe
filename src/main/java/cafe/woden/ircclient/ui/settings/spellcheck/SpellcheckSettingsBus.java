package cafe.woden.ircclient.ui.settings.spellcheck;

import cafe.woden.ircclient.config.properties.UiProperties;
import cafe.woden.ircclient.util.ObservableSettings;
import org.jmolecules.architecture.layered.InterfaceLayer;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

@Component
@InterfaceLayer
@Lazy
public class SpellcheckSettingsBus extends ObservableSettings<SpellcheckSettings> {

  public SpellcheckSettingsBus(UiProperties props) {
    super(initialSettings(props));
  }

  @Override
  public void set(SpellcheckSettings next) {
    super.set(next != null ? next : SpellcheckSettings.defaults());
  }

  private static SpellcheckSettings initialSettings(UiProperties props) {
    return new SpellcheckSettings(
        props == null || props.spellcheckEnabled() == null
            ? true
            : Boolean.TRUE.equals(props.spellcheckEnabled()),
        props == null || props.spellcheckUnderlineEnabled() == null
            ? true
            : Boolean.TRUE.equals(props.spellcheckUnderlineEnabled()),
        props == null || props.spellcheckSuggestOnTabEnabled() == null
            ? true
            : Boolean.TRUE.equals(props.spellcheckSuggestOnTabEnabled()),
        props == null || props.spellcheckHoverSuggestionsEnabled() == null
            ? false
            : Boolean.TRUE.equals(props.spellcheckHoverSuggestionsEnabled()),
        props != null ? props.spellcheckLanguageTag() : SpellcheckSettings.DEFAULT_LANGUAGE_TAG,
        props != null ? props.spellcheckCustomDictionary() : java.util.List.of(),
        props != null
            ? props.spellcheckCompletionPreset()
            : SpellcheckSettings.DEFAULT_COMPLETION_PRESET,
        props != null && props.spellcheckCustomMinPrefixCompletionTokenLength() != null
            ? props.spellcheckCustomMinPrefixCompletionTokenLength()
            : SpellcheckSettings.DEFAULT_CUSTOM_MIN_PREFIX_COMPLETION_TOKEN_LENGTH,
        props != null && props.spellcheckCustomMaxPrefixCompletionExtraChars() != null
            ? props.spellcheckCustomMaxPrefixCompletionExtraChars()
            : SpellcheckSettings.DEFAULT_CUSTOM_MAX_PREFIX_COMPLETION_EXTRA_CHARS,
        props != null && props.spellcheckCustomMaxPrefixLexiconCandidates() != null
            ? props.spellcheckCustomMaxPrefixLexiconCandidates()
            : SpellcheckSettings.DEFAULT_CUSTOM_MAX_PREFIX_LEXICON_CANDIDATES,
        props != null && props.spellcheckCustomPrefixCompletionBonusScore() != null
            ? props.spellcheckCustomPrefixCompletionBonusScore()
            : SpellcheckSettings.DEFAULT_CUSTOM_PREFIX_COMPLETION_BONUS_SCORE,
        props != null && props.spellcheckCustomSourceOrderWeight() != null
            ? props.spellcheckCustomSourceOrderWeight()
            : SpellcheckSettings.DEFAULT_CUSTOM_SOURCE_ORDER_WEIGHT);
  }
}

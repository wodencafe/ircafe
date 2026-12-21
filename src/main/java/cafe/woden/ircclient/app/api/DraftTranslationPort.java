package cafe.woden.ircclient.app.api;

import cafe.woden.ircclient.app.translation.spi.MessageTranslationResult;
import cafe.woden.ircclient.model.TargetRef;
import java.util.concurrent.CompletionStage;
import org.jmolecules.architecture.hexagonal.PrimaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Translates a message the user is still composing. */
@ApplicationLayer
@PrimaryPort
public interface DraftTranslationPort {

  CompletionStage<MessageTranslationResult> translateDraft(
      TargetRef target, String text, String targetLanguage);
}

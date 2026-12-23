package cafe.woden.ircclient.app.api;

import cafe.woden.ircclient.model.TargetRef;
import java.time.Instant;
import org.jmolecules.architecture.hexagonal.PrimaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Requests a translation of a message already shown in a transcript. */
@ApplicationLayer
@PrimaryPort
public interface MessageTranslationRequestPort {

  /** Returns whether a translation was started. */
  boolean requestManualMessageTranslation(
      TargetRef target,
      Instant at,
      String fromNick,
      String messageId,
      String text,
      String targetLanguage);
}

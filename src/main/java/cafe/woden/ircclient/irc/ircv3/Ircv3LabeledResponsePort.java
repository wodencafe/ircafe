package cafe.woden.ircclient.irc.ircv3;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Reads labeled-response outcomes from inbound lines and tags. */
@SecondaryPort
@ApplicationLayer
public interface Ircv3LabeledResponsePort {

  record Observation(String label, Outcome outcome) {
    public Observation {
      label = Objects.toString(label, "").trim();
      outcome = Objects.requireNonNullElse(outcome, Outcome.SUCCESS);
    }
  }

  enum Outcome {
    SUCCESS,
    FAILURE;

    static Outcome from(String raw) {
      return "FAILURE".equalsIgnoreCase(Objects.toString(raw, "")) ? FAILURE : SUCCESS;
    }
  }

  Optional<Observation> fromTags(String command, Map<String, String> tags);

  Optional<Observation> fromRawLine(String command, String rawLine);
}

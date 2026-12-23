package cafe.woden.ircclient.irc.ircv3;

import cafe.woden.ircclient.irc.ircv3.spi.Ircv3OutboundCommandOperation;
import java.time.Instant;
import java.util.Objects;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Plans the raw CHATHISTORY requests. */
@SecondaryPort
@ApplicationLayer
public interface Ircv3ChatHistoryCommandPort {

  record Plan(
      Ircv3OutboundCommandOperation operation,
      String rawLine,
      String target,
      String primarySelector,
      String secondarySelector,
      int limit) {

    public Plan {
      Objects.requireNonNull(operation, "operation");
      Objects.requireNonNull(rawLine, "rawLine");
      Objects.requireNonNull(target, "target");
      Objects.requireNonNull(primarySelector, "primarySelector");
      Objects.requireNonNull(secondarySelector, "secondarySelector");
    }

    public String selectorSummary() {
      return secondarySelector.isEmpty()
          ? primarySelector
          : primarySelector + " .. " + secondarySelector;
    }
  }

  Plan before(String target, String selector, int limit, Instant fallbackTimestamp);

  Plan latest(String target, String selector, int limit);

  Plan between(String target, String startSelector, String endSelector, int limit);

  Plan around(String target, String selector, int limit);

  boolean available();
}

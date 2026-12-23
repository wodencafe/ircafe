package cafe.woden.ircclient.logging.history;

import cafe.woden.ircclient.model.LogKind;
import org.jmolecules.ddd.annotation.ValueObject;

/**
 * One line of history as the transcript needs it: what to show, who said it and when.
 *
 * <p>This is deliberately narrower than a persisted log line, so whoever renders history never has
 * to know how lines are stored.
 *
 * @param outgoing whether the local user sent the line
 * @param messageId the IRCv3 message id, or "" when the line has none
 */
@ValueObject
public record HistoryLine(
    LogKind kind,
    String fromNick,
    String text,
    boolean outgoing,
    long tsEpochMs,
    String messageId) {

  public HistoryLine {
    if (kind == null) kind = LogKind.STATUS;
    if (messageId == null) messageId = "";
  }
}

package cafe.woden.ircclient.app.core;

import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.model.TargetRef;
import jakarta.annotation.Nullable;
import java.util.Locale;
import java.util.Objects;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.jmolecules.architecture.layered.ApplicationLayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Recognizes MemoServ output among inbound messages and forwards it to the MemoServ view. */
@Component
@ApplicationLayer
@RequiredArgsConstructor
public class MediatorMemoServObserver {

  private static final Logger log = LoggerFactory.getLogger(MediatorMemoServObserver.class);

  @NonNull private final UiPort ui;
  @NonNull private final TargetCoordinator targetCoordinator;

  /**
   * Forwards the notice when it is addressed from/to MemoServ or answers the open MemoServ view.
   */
  void observeNotice(
      String sid,
      IrcEvent.Notice event,
      boolean fromSelf,
      boolean suppress,
      @Nullable TargetRef dest) {
    if (fromSelf || suppress) {
      traceNotice(sid, event, fromSelf, suppress, dest, "decision-skip");
      return;
    }
    Signals signals = signals(sid, event);
    if (!signals.any()) {
      return;
    }
    boolean capture = signals.capture();
    log.info(
        "[memoserv] notice decision serverId={} from={} target={} activeTarget={} endpoint={} activeMatches={} serviceLooks={} capture={} textLength={}",
        sid,
        event.from(),
        event.target(),
        signals.active(),
        signals.endpoint(),
        signals.activeMatches(),
        signals.serviceLooks(),
        capture,
        Objects.toString(event.text(), "").length());
    if (!capture) {
      return;
    }
    log.info(
        "[memoserv] captured notice serverId={} from={} target={} dest={} textLength={}",
        sid,
        event.from(),
        event.target(),
        dest,
        Objects.toString(event.text(), "").length());
    ui.observeMemoServNotice(sid, event.at(), event.from(), event.text());
  }

  /**
   * Logs how a possible MemoServ notice moves through inbound handling. Memos are private, so their
   * text is only logged at debug level.
   */
  void traceNotice(
      String sid,
      IrcEvent.Notice event,
      boolean fromSelf,
      boolean suppress,
      @Nullable TargetRef dest,
      String phase) {
    Signals signals = signals(sid, event);
    if (!signals.any()) {
      return;
    }
    log.info(
        "[memoserv] notice {} serverId={} from={} target={} dest={} fromSelf={} suppress={} activeTarget={} endpoint={} activeMatches={} serviceLooks={} textLength={}",
        phase,
        sid,
        event.from(),
        event.target(),
        dest,
        fromSelf,
        suppress,
        signals.active(),
        signals.endpoint(),
        signals.activeMatches(),
        signals.serviceLooks(),
        Objects.toString(event.text(), "").length());
    log.debug("[memoserv] notice text serverId={} preview={}", sid, preview(event.text()));
  }

  /** Forwards a private message already known to come from MemoServ. */
  void observePrivateMessage(String sid, IrcEvent.PrivateMessage event, String peer) {
    tracePrivateMessage(sid, event, peer, "captured");
    ui.observeMemoServNotice(sid, event.at(), event.from(), event.text());
  }

  /**
   * Logs how a MemoServ private message moves through inbound handling. Memos are private, so their
   * text is only logged at debug level.
   */
  void tracePrivateMessage(String sid, IrcEvent.PrivateMessage event, String peer, String phase) {
    log.info(
        "[memoserv] private message {} serverId={} from={} peer={} msgId={} textLength={}",
        phase,
        sid,
        event.from(),
        peer,
        event.messageId(),
        Objects.toString(event.text(), "").length());
    log.debug("[memoserv] private message text serverId={} preview={}", sid, preview(event.text()));
  }

  private Signals signals(String sid, IrcEvent.Notice event) {
    TargetRef active = targetCoordinator.getActiveTarget();
    return new Signals(
        active,
        isMemoServ(event.from()) || isMemoServ(event.target()),
        active != null && active.isMemoServ() && Objects.equals(active.serverId(), sid),
        looksLikeServiceNotice(event.from(), event.text()));
  }

  /** Whether the nick or hostmask names the MemoServ service. */
  static boolean isMemoServ(String from) {
    return "memoserv".equals(normalizedServiceEndpoint(from));
  }

  private static boolean looksLikeServiceNotice(String from, String text) {
    String source = normalizedServiceEndpoint(from);
    return ("server".equals(source) || source.contains("service") || source.contains("."))
        && looksLikeMemoOutput(text);
  }

  private static boolean looksLikeMemoOutput(String text) {
    String body = Objects.toString(text, "").trim();
    if (body.isEmpty()) {
      return false;
    }
    String lower = body.toLowerCase(Locale.ROOT);
    return lower.contains("memo")
        || body.matches("^[-*]?\\s*\\d+\\b.*")
        || (lower.contains("sender") && lower.contains("date"));
  }

  private static String normalizedServiceEndpoint(String from) {
    String source = Objects.toString(from, "").trim();
    if (source.isEmpty()) {
      return "";
    }
    int bang = source.indexOf('!');
    if (bang > 0) {
      source = source.substring(0, bang);
    }
    int at = source.indexOf('@');
    if (at > 0) {
      source = source.substring(0, at);
    }
    source = MediatorInboundEventPreparationService.normalizeNickForCompare(source);
    return Objects.toString(source, "").trim().toLowerCase(Locale.ROOT);
  }

  private static String preview(String value) {
    String text = Objects.toString(value, "").replace('\n', ' ').replace('\r', ' ').trim();
    return text.length() <= 180 ? text : text.substring(0, 177) + "...";
  }

  private record Signals(
      @Nullable TargetRef active, boolean endpoint, boolean activeMatches, boolean serviceLooks) {

    boolean any() {
      return endpoint || activeMatches || serviceLooks;
    }

    boolean capture() {
      return endpoint || (activeMatches && serviceLooks);
    }
  }
}

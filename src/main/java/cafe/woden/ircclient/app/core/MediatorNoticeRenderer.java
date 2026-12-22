package cafe.woden.ircclient.app.core;

import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.state.api.CtcpRoutingPort;
import cafe.woden.ircclient.state.api.CtcpRoutingPort.PendingCtcp;
import java.time.Instant;
import java.util.Map;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.jmolecules.architecture.layered.ApplicationLayer;
import org.springframework.stereotype.Component;

/** Renders inbound notices, routing CTCP replies back to the target that asked for them. */
@Component
@ApplicationLayer
@RequiredArgsConstructor
public class MediatorNoticeRenderer {

  @NonNull private final UiPort ui;
  @NonNull private final TargetCoordinator targetCoordinator;
  @NonNull private final CtcpRoutingPort ctcpRoutingState;
  @NonNull private final MediatorInboundEventPreparationService eventPreparationService;
  @NonNull private final MediatorTargetUiSupport targetUiSupport;

  /**
   * Renders the notice in {@code dest}, or as a CTCP reply where the request was made. A suppressed
   * CTCP reply still completes its pending request.
   */
  void render(
      String sid,
      TargetRef dest,
      Instant at,
      String from,
      String text,
      boolean spoiler,
      boolean suppressOutput,
      String messageId,
      Map<String, String> ircv3Tags) {
    ParsedCtcp ctcp = eventPreparationService.parseCtcp(text);
    if (ctcp != null) {
      PendingCtcp pending =
          ctcpRoutingState.remove(sid, from, ctcp.commandUpper(), pendingToken(ctcp));
      TargetRef replyTarget = pending != null ? pending.target() : dest;
      if (replyTarget != null) {
        if (!suppressOutput) {
          renderCtcpReply(replyTarget, at, replyText(from, ctcp, pending), spoiler);
        }
        return;
      }
    }

    if (suppressOutput) {
      return;
    }
    if (spoiler) {
      ui.appendSpoilerChatAt(dest, at, "(notice) " + from, text, messageId, ircv3Tags);
    } else {
      ui.appendNoticeAt(dest, at, "(notice) " + from, text, messageId, ircv3Tags);
    }
  }

  private void renderCtcpReply(TargetRef target, Instant at, String rendered, boolean spoiler) {
    ui.ensureTargetExists(target);
    if (spoiler) {
      ui.appendSpoilerChatAt(target, at, "(ctcp)", rendered);
    } else {
      ui.appendStatusAt(target, at, "(ctcp)", rendered);
    }
    if (!target.equals(targetCoordinator.getActiveTarget())
        && !targetUiSupport.isMutedChannel(target)) {
      ui.markUnread(target);
    }
  }

  /** Only PING requests are tracked by token; the first word of the reply echoes it. */
  private static String pendingToken(ParsedCtcp ctcp) {
    if (!"PING".equals(ctcp.commandUpper())) {
      return null;
    }
    int space = ctcp.arg().indexOf(' ');
    return space >= 0 ? ctcp.arg().substring(0, space) : ctcp.arg();
  }

  private static String replyText(String from, ParsedCtcp ctcp, PendingCtcp pending) {
    String command = ctcp.commandUpper();
    String arg = ctcp.arg();
    return switch (command) {
      case "VERSION" -> from + " VERSION: " + (arg.isBlank() ? "(no version)" : arg);
      case "TIME" -> from + " TIME: " + (arg.isBlank() ? "(no time)" : arg);
      case "PING" ->
          pending != null
              ? from
                  + " PING reply: "
                  + Math.max(0L, System.currentTimeMillis() - pending.startedMs())
                  + "ms"
              : from + " PING: " + (arg.isBlank() ? "(no payload)" : arg);
      default -> from + " " + command + (arg.isBlank() ? "" : ": " + arg);
    };
  }
}

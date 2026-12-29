package cafe.woden.ircclient.ui.coordinator;

import cafe.woden.ircclient.irc.port.IrcMediatorInteractionPort;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.bus.TargetActivationBus;
import cafe.woden.ircclient.ui.chat.ChatDockable;
import cafe.woden.ircclient.ui.memoserv.MemoServPanel;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import java.time.Instant;
import java.util.Objects;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Sends MemoServ panel commands to the active server and forwards MemoServ notices for {@link
 * ChatDockable}.
 *
 * <p>Memo text is private, so it must only ever be logged at debug level.
 */
public final class ChatMemoServCoordinator {

  private static final Logger log = LoggerFactory.getLogger(ChatMemoServCoordinator.class);
  private static final int MAX_PREVIEW_LENGTH = 180;

  private final MemoServPanel memoServPanel;
  private final Supplier<TargetRef> activeTargetSupplier;
  private final TargetActivationBus activationBus;
  private final IrcMediatorInteractionPort irc;
  private final CompositeDisposable pendingSends;

  /**
   * @param pendingSends owned by the caller, which disposes it to cancel unfinished sends
   */
  public ChatMemoServCoordinator(
      MemoServPanel memoServPanel,
      Supplier<TargetRef> activeTargetSupplier,
      TargetActivationBus activationBus,
      IrcMediatorInteractionPort irc,
      CompositeDisposable pendingSends) {
    this.memoServPanel = Objects.requireNonNull(memoServPanel, "memoServPanel");
    this.activeTargetSupplier =
        Objects.requireNonNull(activeTargetSupplier, "activeTargetSupplier");
    this.activationBus = Objects.requireNonNull(activationBus, "activationBus");
    this.irc = Objects.requireNonNull(irc, "irc");
    this.pendingSends = Objects.requireNonNull(pendingSends, "pendingSends");
  }

  public void bind() {
    memoServPanel.setOnEmitCommand(this::sendCommand);
  }

  public void observeNotice(String serverId, Instant at, String from, String text) {
    log.info(
        "[memoserv] forwarding notice to panel serverId={} from={} textLength={}",
        serverId,
        from,
        Objects.toString(text, "").length());
    log.debug("[memoserv] notice text serverId={} preview={}", serverId, preview(text));
    memoServPanel.observeMemoServNotice(serverId, at, from, text);
  }

  void sendCommand(String line) {
    String command = Objects.toString(line, "").trim();
    TargetRef target = activeTargetSupplier.get();
    if (command.isEmpty()) {
      log.info("[memoserv] dropped empty command activeTarget={}", target);
      return;
    }
    String verb = commandVerb(command);
    log.debug("[memoserv] command text preview={}", preview(command));
    if (target == null || !target.isMemoServ()) {
      log.info(
          "[memoserv] dropped command because active target is not MemoServ activeTarget={} verb={}",
          target,
          verb);
      return;
    }
    if (command.indexOf('\n') >= 0 || command.indexOf('\r') >= 0) {
      log.info(
          "[memoserv] dropped command containing newline serverId={} verb={}",
          target.serverId(),
          verb);
      return;
    }
    activationBus.activate(target);
    String serverId = Objects.toString(target.serverId(), "").trim();
    if (serverId.isEmpty()) {
      log.info(
          "[memoserv] dropped command because server id is blank target={} verb={}", target, verb);
      return;
    }
    log.info(
        "[memoserv] sending raw command serverId={} verb={} commandLength={}",
        serverId,
        verb,
        command.length());
    pendingSends.add(
        irc.sendRaw(serverId, "PRIVMSG MemoServ :" + command)
            .subscribe(
                () -> log.info("[memoserv] raw command sent serverId={} verb={}", serverId, verb),
                err ->
                    log.warn(
                        "[ircafe] MemoServ command send failed serverId={} verb={} commandLength={}",
                        serverId,
                        verb,
                        command.length(),
                        err)));
  }

  /** The first word only, which is safe to log because it never contains memo text. */
  private static String commandVerb(String command) {
    return command.split("\\s", 2)[0];
  }

  private static String preview(String value) {
    String text = Objects.toString(value, "").replace('\n', ' ').replace('\r', ' ').trim();
    if (text.length() <= MAX_PREVIEW_LENGTH) return text;
    return text.substring(0, MAX_PREVIEW_LENGTH - 3) + "...";
  }
}

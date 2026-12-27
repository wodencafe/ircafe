package cafe.woden.ircclient.irc.pircbotx.emit;

import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.irc.ServerIrcEvent;
import cafe.woden.ircclient.irc.ircv3.Ircv3ServerTimeRuntimeSupport;
import cafe.woden.ircclient.irc.pircbotx.parse.ParsedIrcLine;
import cafe.woden.ircclient.irc.pircbotx.parse.PircbotxInboundLineParsers;
import cafe.woden.ircclient.irc.pircbotx.parse.PircbotxLineParseUtil;
import cafe.woden.ircclient.irc.pircbotx.support.PircbotxUtil;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Function;
import lombok.NonNull;
import org.pircbotx.PircBotX;
import org.pircbotx.hooks.events.UnknownEvent;

/** Emits structured CTCP request events from raw unknown PRIVMSG/NOTICE lines. */
public final class PircbotxUnknownCtcpEmitter {
  @NonNull private final String serverId;
  @NonNull private final Consumer<ServerIrcEvent> emit;
  @NonNull private final BiPredicate<PircBotX, String> nickMatchesSelf;
  @NonNull private final BiPredicate<PircBotX, String> selfEchoDetector;
  @NonNull private final Function<PircBotX, String> selfNickResolver;
  @NonNull private final Ircv3ServerTimeRuntimeSupport serverTimeRuntimeSupport;

  public PircbotxUnknownCtcpEmitter(
      String serverId,
      Consumer<ServerIrcEvent> emit,
      BiPredicate<PircBotX, String> nickMatchesSelf,
      BiPredicate<PircBotX, String> selfEchoDetector,
      Function<PircBotX, String> selfNickResolver,
      Ircv3ServerTimeRuntimeSupport serverTimeRuntimeSupport) {
    this.serverId = Objects.requireNonNull(serverId, "serverId");
    this.emit = Objects.requireNonNull(emit, "emit");
    this.nickMatchesSelf = Objects.requireNonNull(nickMatchesSelf, "nickMatchesSelf");
    this.selfEchoDetector = Objects.requireNonNull(selfEchoDetector, "selfEchoDetector");
    this.selfNickResolver = Objects.requireNonNull(selfNickResolver, "selfNickResolver");
    this.serverTimeRuntimeSupport =
        Objects.requireNonNull(serverTimeRuntimeSupport, "serverTimeRuntimeSupport");
  }

  public boolean maybeEmit(
      UnknownEvent event,
      String lineWithTags,
      String normalizedRawLine,
      ParsedIrcLine parsedRawLine) {
    ParsedIrcLine parsed = parsedRawLine;
    if (parsed == null) {
      parsed = PircbotxInboundLineParsers.parseIrcLine(normalizedRawLine);
    }
    if (parsed == null) return false;

    String rawCmd = Objects.toString(parsed.command(), "").trim().toUpperCase(Locale.ROOT);
    if (!"PRIVMSG".equals(rawCmd) && !"NOTICE".equals(rawCmd)) return false;

    String rawTrailing = PircbotxInboundLineParsers.rawTrailingFromIrcLine(lineWithTags);
    ParsedCtcp ctcp = parseCtcpPayload(rawTrailing);
    if (ctcp == null) {
      ctcp = parseCtcpPayload(parsed.trailing());
    }
    if (ctcp == null) return false;

    String from =
        Objects.toString(PircbotxInboundLineParsers.nickFromPrefix(parsed.prefix()), "").trim();
    if (from.isEmpty()) {
      from = Objects.toString(event != null ? event.getNick() : "", "").trim();
    }
    if (from.isEmpty()) from = "server";

    PircBotX bot = event != null ? event.getBot() : null;
    if (nickMatchesSelf.test(bot, from)) return true;
    if (selfEchoDetector.test(bot, from)) return true;

    String botNick = Objects.toString(selfNickResolver.apply(bot), "").trim();
    List<String> params = parsed.params();
    String destination =
        (params == null || params.isEmpty()) ? "" : Objects.toString(params.getFirst(), "").trim();
    String channel = PircbotxLineParseUtil.looksLikeChannel(destination) ? destination : null;
    if (channel == null
        && !destination.isBlank()
        && !botNick.isBlank()
        && !destination.equalsIgnoreCase(botNick)) {
      return true;
    }

    Instant at = serverTimeRuntimeSupport.resolveRawLineOrNow(lineWithTags);
    emit.accept(
        new ServerIrcEvent(
            serverId,
            new IrcEvent.CtcpRequestReceived(
                at, from, ctcp.commandUpper(), ctcp.argument(), channel)));
    return true;
  }

  private static ParsedCtcp parseCtcpPayload(String message) {
    if (!PircbotxUtil.isCtcpWrapped(message)) return null;
    String inner = message.substring(1, message.length() - 1).trim();
    if (inner.isEmpty()) return null;

    int sp = inner.indexOf(' ');
    String cmd = (sp >= 0) ? inner.substring(0, sp) : inner;
    String arg = (sp >= 0) ? inner.substring(sp + 1).trim() : "";
    String commandUpper = Objects.toString(cmd, "").trim().toUpperCase(Locale.ROOT);
    if (commandUpper.isEmpty()) return null;
    return new ParsedCtcp(commandUpper, arg.isBlank() ? null : arg);
  }

  private record ParsedCtcp(String commandUpper, String argument) {}
}

package cafe.woden.ircclient.irc.pircbotx.listener;

import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.irc.ServerIrcEvent;
import cafe.woden.ircclient.irc.ircv3.Ircv3ServerTimeRuntimeSupport;
import cafe.woden.ircclient.irc.pircbotx.parse.ParsedIrcLine;
import cafe.woden.ircclient.irc.pircbotx.parse.PircbotxInboundLineParsers;
import cafe.woden.ircclient.irc.pircbotx.parse.PircbotxLineParseUtil;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Function;
import lombok.AccessLevel;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.pircbotx.PircBotX;
import org.pircbotx.User;
import org.pircbotx.hooks.events.FingerEvent;
import org.pircbotx.hooks.types.GenericCTCPEvent;
import org.pircbotx.hooks.types.GenericChannelUserEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Handles inbound library-level CTCP requests and optional auto-replies. */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
final class PircbotxInboundCtcpHandler {
  private static final Logger log = LoggerFactory.getLogger(PircbotxInboundCtcpHandler.class);

  @NonNull private final String serverId;
  @NonNull private final BiPredicate<PircBotX, String> nickMatchesSelf;
  @NonNull private final BiPredicate<PircBotX, String> selfEchoDetector;
  @NonNull private final Function<PircBotX, String> selfNickResolver;
  @NonNull private final Function<Object, String> rawLineResolver;
  @NonNull private final Function<Object, String> privateTargetResolver;
  @NonNull private final BiConsumer<String, User> hostmaskObserver;
  @NonNull private final Consumer<ServerIrcEvent> emit;
  @NonNull private final PircbotxCtcpRequestHandler autoReplySender;
  @NonNull private final Ircv3ServerTimeRuntimeSupport serverTimeRuntimeSupport;

  void onGenericCtcp(GenericCTCPEvent event) {
    String command = deriveCommand(event);
    String argument = deriveArgument(event);
    CtcpRoute route = prepareRoute(event, command, argument);
    if (route == null) return;

    emit.accept(
        new ServerIrcEvent(
            serverId,
            new IrcEvent.CtcpRequestReceived(
                route.at(), route.from(), route.command(), route.argument(), route.channel())));

    if (route.shouldAutoReply()) {
      String wrapped =
          "\u0001"
              + route.command()
              + ((route.argument() != null && !route.argument().isBlank())
                  ? (" " + route.argument())
                  : "")
              + "\u0001";
      autoReplySender.handle(route.bot(), route.from(), wrapped);
    }
  }

  void onFinger(FingerEvent event) {
    CtcpRoute route = prepareRoute(event, "FINGER", null);
    if (route == null) return;

    emit.accept(
        new ServerIrcEvent(
            serverId,
            new IrcEvent.CtcpRequestReceived(
                route.at(), route.from(), route.command(), route.argument(), route.channel())));

    if (route.shouldAutoReply()) {
      autoReplySender.handle(route.bot(), route.from(), "\u0001FINGER\u0001");
    }
  }

  private CtcpRoute prepareRoute(
      GenericChannelUserEvent event, String commandUpper, String argument) {
    Instant at = serverTimeRuntimeSupport.resolveEventOrNow(event);
    log.info("CTCP: {}", event);

    PircBotX bot = event != null ? event.getBot() : null;
    String botNick = Objects.toString(selfNickResolver.apply(bot), "").trim();
    String from =
        Objects.toString(
                event != null && event.getUser() != null ? event.getUser().getNick() : "", "")
            .trim();
    String rawLine = Objects.toString(rawLineResolver.apply(event), "");
    String normalizedRaw = PircbotxLineParseUtil.normalizeIrcLineForParsing(rawLine);
    ParsedIrcLine rawParsed = PircbotxInboundLineParsers.parseIrcLine(normalizedRaw);
    String rawFrom =
        Objects.toString(
                rawParsed == null
                    ? ""
                    : PircbotxInboundLineParsers.nickFromPrefix(rawParsed.prefix()),
                "")
            .trim();
    if (from.isBlank() && !rawFrom.isBlank()) {
      from = rawFrom;
    }
    if (from.isBlank()) from = "server";

    boolean fromSelf = nickMatchesSelf.test(bot, from);
    boolean rawFromSelf = nickMatchesSelf.test(bot, rawFrom);
    boolean selfEcho = selfEchoDetector.test(bot, from);

    if (fromSelf) {
      return null;
    }
    if (rawFromSelf) {
      return null;
    }
    if (selfEcho) {
      return null;
    }

    String pmDest = null;
    if (event != null && event.getChannel() == null) {
      pmDest = Objects.toString(privateTargetResolver.apply(event), "").trim();
      if (pmDest.isBlank()
          && rawParsed != null
          && rawParsed.params() != null
          && !rawParsed.params().isEmpty()) {
        pmDest = Objects.toString(rawParsed.params().getFirst(), "").trim();
      }
      boolean pmDestKnown = !pmDest.isBlank();
      boolean destMismatch = pmDestKnown && !botNick.isBlank() && !pmDest.equalsIgnoreCase(botNick);
      if (destMismatch) {
        return null;
      }
    }

    if (event != null && event.getUser() != null) {
      String ch = (event.getChannel() != null) ? event.getChannel().getName() : "";
      hostmaskObserver.accept(ch, event.getUser());
    }

    String channel =
        (event != null && event.getChannel() != null) ? event.getChannel().getName() : null;
    boolean pmDestKnown = pmDest != null && !pmDest.isBlank();
    boolean shouldAutoReply =
        event != null
            && event.getChannel() == null
            && !botNick.isBlank()
            && (!pmDestKnown || pmDest.equalsIgnoreCase(botNick));
    return new CtcpRoute(at, bot, from, commandUpper, argument, channel, shouldAutoReply);
  }

  private static String deriveArgument(GenericCTCPEvent event) {
    if (event == null) return null;
    try {
      java.lang.reflect.Method m = event.getClass().getMethod("getPingValue");
      Object v = m.invoke(event);
      if (v != null) return v.toString();
    } catch (Exception ignored) {
    }
    return null;
  }

  private static String deriveCommand(GenericCTCPEvent event) {
    String simple = (event == null) ? "CTCP" : event.getClass().getSimpleName();
    String cmd =
        simple.endsWith("Event") ? simple.substring(0, simple.length() - "Event".length()) : simple;
    cmd = cmd.toUpperCase(Locale.ROOT);
    return cmd.isBlank() ? "CTCP" : cmd;
  }

  private record CtcpRoute(
      Instant at,
      PircBotX bot,
      String from,
      String command,
      String argument,
      String channel,
      boolean shouldAutoReply) {}
}

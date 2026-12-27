package cafe.woden.ircclient.ui.channellist;

import cafe.woden.ircclient.state.api.ModeVocabulary;
import cafe.woden.ircclient.state.api.NegotiatedModeSemantics;
import cafe.woden.ircclient.ui.localization.UiMessages;
import java.util.ArrayList;
import java.util.Objects;

/** Turns a raw channel mode string such as {@code +ntk key} into readable text. */
final class ChannelModeSummaryFormatter {

  private final UiMessages messages;

  ChannelModeSummaryFormatter(UiMessages messages) {
    this.messages = Objects.requireNonNull(messages, "messages");
  }

  /** Describes each mode in {@code rawModes} on its own line, or explains that none are known. */
  String format(ModeVocabulary vocabulary, String rawModes) {
    String raw = Objects.toString(rawModes, "").trim();
    if (raw.isEmpty() || "(unknown)".equalsIgnoreCase(raw)) {
      return message("channelList.modeSummary.empty");
    }

    String[] toks = raw.split("\\s+");
    if (toks.length == 0) {
      return message("channelList.modeSummary.empty");
    }
    String modeSeq = toks[0];
    ArrayList<String> args = new ArrayList<>();
    for (int i = 1; i < toks.length; i++) {
      args.add(toks[i]);
    }

    ArrayList<String> lines = new ArrayList<>();
    int argIdx = 0;
    boolean adding = true;
    for (int i = 0; i < modeSeq.length(); i++) {
      char mode = modeSeq.charAt(i);
      if (mode == '+') {
        adding = true;
        continue;
      }
      if (mode == '-') {
        adding = false;
        continue;
      }
      String arg = null;
      if (NegotiatedModeSemantics.takesArgument(vocabulary, mode, adding) && argIdx < args.size()) {
        arg = args.get(argIdx++);
      }
      lines.add(describeOneMode(vocabulary, mode, adding, arg));
    }
    if (lines.isEmpty()) {
      return message("channelList.modeSummary.empty");
    }
    return String.join("\n", lines);
  }

  private String describeOneMode(ModeVocabulary vocabulary, char mode, boolean adding, String arg) {
    String sign = adding ? "+" : "-";
    String modeName = String.valueOf(mode);
    if (mode == 't') {
      return message(
          adding ? "channelList.modeSummary.topic.locked" : "channelList.modeSummary.topic.open");
    }
    if (mode == 'n') {
      return message(
          adding
              ? "channelList.modeSummary.noOutside.block"
              : "channelList.modeSummary.noOutside.allow");
    }
    if (mode == 'm') {
      return message(
          adding
              ? "channelList.modeSummary.moderated.enabled"
              : "channelList.modeSummary.moderated.disabled");
    }
    if (mode == 'i') {
      return message(
          adding
              ? "channelList.modeSummary.inviteOnly.enabled"
              : "channelList.modeSummary.inviteOnly.disabled");
    }
    if (mode == 's') {
      return message(
          adding
              ? "channelList.modeSummary.secret.enabled"
              : "channelList.modeSummary.secret.disabled");
    }
    if (mode == 'p') {
      return message(
          adding
              ? "channelList.modeSummary.private.enabled"
              : "channelList.modeSummary.private.disabled");
    }
    if (mode == 'r') {
      return message(
          adding
              ? "channelList.modeSummary.registeredOnly.enabled"
              : "channelList.modeSummary.registeredOnly.disabled");
    }
    if (mode == 'k') {
      return message(
          adding ? "channelList.modeSummary.key.set" : "channelList.modeSummary.key.removed");
    }
    if (mode == 'l') {
      return adding
          ? message(
              "channelList.modeSummary.limit.set",
              fallback(arg, message("channelList.modeSummary.fallback.set")))
          : message("channelList.modeSummary.limit.removed");
    }
    if (mode == 'b') {
      return adding
          ? message(
              "channelList.modeSummary.ban.add",
              fallback(arg, message("channelList.modeSummary.fallback.mask")))
          : message(
              "channelList.modeSummary.ban.remove",
              fallback(arg, message("channelList.modeSummary.fallback.mask")));
    }
    if (vocabulary.isExceptsMode(mode)) {
      return adding
          ? message(
              "channelList.modeSummary.banException.add",
              sign,
              modeName,
              fallback(arg, message("channelList.modeSummary.fallback.mask")))
          : message(
              "channelList.modeSummary.banException.remove",
              sign,
              modeName,
              fallback(arg, message("channelList.modeSummary.fallback.mask")));
    }
    if (vocabulary.isInvexMode(mode)) {
      return adding
          ? message(
              "channelList.modeSummary.inviteException.add",
              sign,
              modeName,
              fallback(arg, message("channelList.modeSummary.fallback.mask")))
          : message(
              "channelList.modeSummary.inviteException.remove",
              sign,
              modeName,
              fallback(arg, message("channelList.modeSummary.fallback.mask")));
    }

    boolean listMode = NegotiatedModeSemantics.isListMode(vocabulary, mode, arg);
    if (mode == 'q' && listMode) {
      return adding
          ? message(
              "channelList.modeSummary.quiet.add",
              fallback(arg, message("channelList.modeSummary.fallback.mask")))
          : message(
              "channelList.modeSummary.quiet.remove",
              fallback(arg, message("channelList.modeSummary.fallback.mask")));
    }

    if (NegotiatedModeSemantics.isStatusMode(vocabulary, mode, arg)) {
      String nick = fallback(arg, message("channelList.modeSummary.fallback.nick"));
      return switch (mode) {
        case 'q' ->
            message(
                adding
                    ? "channelList.modeSummary.status.owner.add"
                    : "channelList.modeSummary.status.owner.remove",
                nick);
        case 'o' ->
            message(
                adding
                    ? "channelList.modeSummary.status.operator.add"
                    : "channelList.modeSummary.status.operator.remove",
                nick);
        case 'h' ->
            message(
                adding
                    ? "channelList.modeSummary.status.halfOperator.add"
                    : "channelList.modeSummary.status.halfOperator.remove",
                nick);
        case 'a' ->
            message(
                adding
                    ? "channelList.modeSummary.status.admin.add"
                    : "channelList.modeSummary.status.admin.remove",
                nick);
        case 'v' ->
            message(
                adding
                    ? "channelList.modeSummary.status.voice.add"
                    : "channelList.modeSummary.status.voice.remove",
                nick);
        default ->
            message(
                adding
                    ? "channelList.modeSummary.status.generic.add"
                    : "channelList.modeSummary.status.generic.remove",
                sign,
                modeName,
                nick);
      };
    }

    if (listMode) {
      return adding
          ? message(
              "channelList.modeSummary.list.add",
              sign,
              modeName,
              fallback(arg, message("channelList.modeSummary.fallback.mask")))
          : message(
              "channelList.modeSummary.list.remove",
              sign,
              modeName,
              fallback(arg, message("channelList.modeSummary.fallback.mask")));
    }

    if (NegotiatedModeSemantics.takesArgument(vocabulary, mode, adding)) {
      if (adding) {
        return message(
            "channelList.modeSummary.networkSpecific.withArg",
            sign,
            modeName,
            fallback(arg, message("channelList.modeSummary.fallback.set")));
      }
      return arg == null || arg.isBlank()
          ? message("channelList.modeSummary.networkSpecific.removed", sign, modeName)
          : message("channelList.modeSummary.networkSpecific.removedWithArg", sign, modeName, arg);
    }
    return message("channelList.modeSummary.networkSpecific.noArg", sign, modeName);
  }

  private String message(String code, Object... args) {
    return messages.text(code, args);
  }

  private static String fallback(String value, String fallback) {
    String v = Objects.toString(value, "").trim();
    return v.isEmpty() ? Objects.toString(fallback, "") : v;
  }
}

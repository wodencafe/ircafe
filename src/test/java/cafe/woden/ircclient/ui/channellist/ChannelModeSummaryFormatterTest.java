package cafe.woden.ircclient.ui.channellist;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cafe.woden.ircclient.state.api.ModeVocabulary;
import cafe.woden.ircclient.state.internal.ServerIsupportState;
import cafe.woden.ircclient.ui.localization.UiMessages;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class ChannelModeSummaryFormatterTest {

  private static final String EMPTY =
      "No channel mode snapshot available yet. Use Refresh Modes to request /mode.";

  private final ChannelModeSummaryFormatter formatter =
      new ChannelModeSummaryFormatter(UiMessages.bundledDefaults());

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", "   ", "(unknown)", "(Unknown)", "+", "+-"})
  void explainsWhenNoModesAreKnown(String rawModes) {
    assertEquals(EMPTY, format(rawModes));
  }

  @ParameterizedTest
  @CsvSource({
    "+t, +t topic changes limited to operators",
    "-t, -t topic open to everyone",
    "+n, +n blocks outside messages",
    "-n, -n allows outside messages",
    "+m, +m channel is moderated",
    "-m, -m channel is unmoderated",
    "+i, +i invite-only channel",
    "-i, -i invite-only disabled",
    "+s, +s secret channel",
    "-s, -s secret mode removed",
    "+p, +p private channel",
    "-p, -p private mode removed",
    "+r, +r registered-only channel",
    "-r, -r registered-only disabled",
    "-k key, -k channel key removed",
    "+l 50, +l user limit 50",
    "+l, +l user limit set",
    "-l, -l user limit removed",
    "+b *!*@bad, +b ban list entry *!*@bad",
    "-b, -b ban list entry removed (mask)",
    "+e *!*@ok, +e ban exception *!*@ok",
    "-e *!*@ok, -e ban exception removed *!*@ok",
    "+I *!*@ok, +I invite exception *!*@ok",
    "-I *!*@ok, -I invite exception removed *!*@ok",
    "+q alice, +q channel owner status for alice",
    "-q alice, -q channel owner status removed for alice",
    "+q *!*@loud, +q quiet rule *!*@loud",
    "-q *!*@loud, -q quiet rule removed *!*@loud",
    "+a alice, +a admin status for alice",
    "-a alice, -a admin status removed for alice",
    "+o alice, +o channel operator status for alice",
    "-o, -o channel operator status removed for (nick)",
    "+h alice, +h half-operator status for alice",
    "-h alice, -h half-operator status removed for alice",
    "+v alice, +v voice status for alice",
    "-v alice, -v voice status removed for alice",
    "+y alice, +y status for alice",
    "-y alice, -y status removed for alice",
    "+f 5:10, +f network-specific mode 5:10",
    "+f, +f network-specific mode set",
    "-f, -f network-specific mode removed",
    "-f 5:10, -f network-specific mode removed 5:10",
    "+C, +C network-specific mode"
  })
  void describesEachMode(String rawModes, String expected) {
    assertEquals(expected, format(rawModes));
  }

  @Test
  void doesNotRevealTheChannelKey() {
    assertEquals("+k channel key set", format("+k hunter2"));
  }

  @Test
  void matchesArgumentsToTheModesThatTakeThem() {
    assertEquals(
        """
        +n blocks outside messages
        +k channel key set
        +l user limit 25
        -m channel is unmoderated
        -l user limit removed
        +o channel operator status for alice\
        """,
        format("  +nkl-ml+o   hunter2 25  alice "));
  }

  @Test
  void usesTheModesTheServerAdvertised() {
    ServerIsupportState isupport = new ServerIsupportState();
    isupport.applyIsupportToken("libera", "PREFIX", "(ov)@+");
    isupport.applyIsupportToken("libera", "CHANMODES", "bqZ,,,");
    ModeVocabulary vocabulary = isupport.vocabularyForServer("libera");

    assertEquals("+q quiet rule alice", formatter.format(vocabulary, "+q alice"));
    assertEquals("+Z list entry spam", formatter.format(vocabulary, "+Z spam"));
    assertEquals("-Z list entry removed spam", formatter.format(vocabulary, "-Z spam"));
  }

  private String format(String rawModes) {
    return formatter.format(ModeVocabulary.fallback(), rawModes);
  }
}

package cafe.woden.ircclient.ui.channellist;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cafe.woden.ircclient.state.internal.ServerIsupportState;
import cafe.woden.ircclient.ui.localization.UiMessages;
import org.junit.jupiter.api.Test;

class ChannelModeSnapshotsTest {

  private static final String OWNER_ALICE = "+q channel owner status for alice";

  private final ChannelModeSnapshots snapshots =
      new ChannelModeSnapshots(new ChannelModeSummaryFormatter(UiMessages.bundledDefaults()));

  @Test
  void findsModesWhateverTheChannelCaseOrPadding() {
    snapshots.put(" libera ", " #IRCafe ", " +nt ", " topic locked ");

    assertEquals("+nt", snapshots.rawModes("libera", "#ircafe"));
    assertEquals("+nt", snapshots.rawModes(" libera", "#IRCAFE "));
    assertEquals("topic locked", snapshots.summary("libera", "#ircafe", "+m"));
  }

  @Test
  void keepsServersAndChannelsApart() {
    snapshots.put("libera", "#one", "+n", "");
    snapshots.put("oftc", "#one", "+t", "");

    assertEquals("+n", snapshots.rawModes("libera", "#one"));
    assertEquals("+t", snapshots.rawModes("oftc", "#one"));
    assertEquals("", snapshots.rawModes("libera", "#two"));
    assertEquals("", snapshots.rawModes("other", "#one"));
  }

  @Test
  void ignoresBlankServersAndNamesThatAreNotChannels() {
    snapshots.put("", "#one", "+n", "");
    snapshots.put(null, "#one", "+n", "");
    snapshots.put("libera", "alice", "+n", "");
    snapshots.put("libera", null, "+n", "");

    assertEquals("", snapshots.rawModes("", "#one"));
    assertEquals("", snapshots.rawModes(null, "#one"));
    assertEquals("", snapshots.rawModes("libera", "alice"));
    assertEquals("", snapshots.rawModes("libera", null));
  }

  @Test
  void blankValuesForgetTheChannelOnly() {
    snapshots.put("libera", "#one", "+n", "one");
    snapshots.put("libera", "#two", "+t", "two");

    snapshots.put("libera", "#ONE", " ", null);

    assertEquals("", snapshots.rawModes("libera", "#one"));
    assertEquals("+t", snapshots.rawModes("libera", "#two"));
  }

  @Test
  void rawModesFallBackToTheRowAndThenToUnknown() {
    assertEquals("+m", snapshots.rawModesOr("libera", "#one", " +m "));
    assertEquals("(Unknown)", snapshots.rawModesOr("libera", "#one", null));
    assertEquals("(Unknown)", snapshots.rawModesOr("libera", "#one", "(unknown)"));

    snapshots.put("libera", "#one", "+n", "");
    assertEquals("+n", snapshots.rawModesOr("libera", "#one", "+m"));
  }

  @Test
  void summaryDescribesTheFallbackWhenNoneWasReported() {
    snapshots.put("libera", "#one", "+n", "");

    assertEquals("+m channel is moderated", snapshots.summary("libera", "#one", "+m"));
  }

  @Test
  void describesModesInTheServersOwnVocabulary() {
    ServerIsupportState isupport = new ServerIsupportState();
    isupport.applyIsupportToken("libera", "PREFIX", "(ov)@+");
    isupport.applyIsupportToken("libera", "CHANMODES", "bq,,,");
    snapshots.setVocabularyProvider(isupport::vocabularyForServer);

    assertEquals("+q quiet rule alice", snapshots.describe(" libera ", "+q alice"));
  }

  @Test
  void usesStandardModesWhenTheVocabularyIsUnavailable() {
    snapshots.setVocabularyProvider(null);
    assertEquals(OWNER_ALICE, snapshots.describe("libera", "+q alice"));

    snapshots.setVocabularyProvider(server -> null);
    assertEquals(OWNER_ALICE, snapshots.describe("libera", "+q alice"));

    snapshots.setVocabularyProvider(
        server -> {
          throw new IllegalStateException("not connected");
        });
    assertEquals(OWNER_ALICE, snapshots.describe("libera", "+q alice"));
  }
}

package cafe.woden.ircclient.ui.chat.transcript.history;

/** Assembles the replay collaborators the way Spring wires them, for tests that build by hand. */
public final class HistoryReplayTestSupport {

  private HistoryReplayTestSupport() {}

  public static ChatHistoryReplayAdapter replayAdapterFor(HistoryReplayTranscript transcripts) {
    OlderHistoryPager pager = new OlderHistoryPager(transcripts);
    return new ChatHistoryReplayAdapter(
        transcripts,
        pager,
        new InitialHistoryPrefiller(transcripts, pager),
        new TranscriptContentWatcher(transcripts));
  }
}

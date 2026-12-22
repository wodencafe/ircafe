package cafe.woden.ircclient.logging.history;

/** Assembles the replay collaborators the way Spring wires them, for tests that build by hand. */
final class HistoryReplayTestSupport {

  private HistoryReplayTestSupport() {}

  static ChatHistoryTranscriptReplayer replayerFor(ChatHistoryTranscriptPort transcripts) {
    OlderHistoryPager pager = new OlderHistoryPager(transcripts);
    return new ChatHistoryTranscriptReplayer(
        transcripts,
        pager,
        new InitialHistoryPrefiller(transcripts, pager),
        new TranscriptContentWatcher(transcripts));
  }
}

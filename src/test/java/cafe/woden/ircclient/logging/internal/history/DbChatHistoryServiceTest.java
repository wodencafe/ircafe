package cafe.woden.ircclient.logging.internal.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.ChatHistoryFeaturePort;
import cafe.woden.ircclient.irc.playback.IrcBouncerPlaybackPort;
import cafe.woden.ircclient.irc.port.IrcChatHistoryPort;
import cafe.woden.ircclient.logging.history.HistoryLine;
import cafe.woden.ircclient.logging.history.LoadOlderControlState;
import cafe.woden.ircclient.logging.history.LoadOlderResult;
import cafe.woden.ircclient.logging.history.LogCursor;
import cafe.woden.ircclient.logging.internal.ChatLogRepository;
import cafe.woden.ircclient.logging.internal.LogLine;
import cafe.woden.ircclient.logging.internal.LogRow;
import cafe.woden.ircclient.model.LogDirection;
import cafe.woden.ircclient.model.LogKind;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.chat.transcript.history.HistoryReplayTestSupport;
import cafe.woden.ircclient.ui.chat.transcript.history.HistoryReplayTranscript;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class DbChatHistoryServiceTest {

  private static final String SERVER = "libera";
  private static final String CHANNEL = "#ircafe";
  private static final TargetRef TARGET = new TargetRef(SERVER, CHANNEL);

  /** Where the initial prefill leaves the paging cursor: the oldest row it rendered. */
  private static final LogCursor PREFILL_CURSOR = new LogCursor(2000L, 2L);

  private final ChatLogRepository repo = mock(ChatLogRepository.class);
  private final HistoryReplayTranscript transcripts = mock(HistoryReplayTranscript.class);
  private final ExecutorService worker = Executors.newSingleThreadExecutor();

  private final DbChatHistoryService service =
      new DbChatHistoryService(
          repo,
          null,
          transcripts,
          mock(IrcChatHistoryPort.class),
          mock(IrcBouncerPlaybackPort.class),
          mock(ChatHistoryIngestBus.class),
          mock(ChatHistoryFeaturePort.class),
          worker,
          HistoryReplayTestSupport.replayAdapterFor(transcripts));

  private BooleanSupplier pagingControlHandler;

  @BeforeEach
  void prefillSoThatOlderHistoryCanBePaged() throws Exception {
    when(transcripts.chatHistoryInitialLoadLines()).thenReturn(50);
    when(transcripts.chatHistoryPageSize()).thenReturn(2);
    when(repo.fetchRecentRows(SERVER, CHANNEL, 50))
        // Mutable, like the JDBC result the prefill reverses in place.
        .thenReturn(new ArrayList<>(List.of(row(3L, 3000L, "d"), row(2L, 2000L, "c"))));
    when(repo.hasOlderRows(SERVER, CHANNEL, 2000L, 2L)).thenReturn(true);

    service.onTargetSelected(TARGET);
    flushWorkerThenEdt();

    ArgumentCaptor<BooleanSupplier> handler = ArgumentCaptor.forClass(BooleanSupplier.class);
    verify(transcripts).setLoadOlderMessagesControlHandler(eq(TARGET), handler.capture());
    pagingControlHandler = handler.getValue();
    assertTrue(service.canLoadOlder(TARGET));
  }

  @AfterEach
  void stopWorker() throws Exception {
    worker.shutdownNow();
    worker.awaitTermination(3, TimeUnit.SECONDS);
  }

  @Test
  void nothingIsFetchedUntilTheLoadIsSubscribed() {
    var neverSubscribed = service.loadOlder(TARGET, 2);

    verify(repo, never()).fetchOlderRows(any(), any(), anyLong(), anyLong(), anyInt());
    // The unsubscribed load must not have taken the in-flight guard either.
    assertTrue(service.canLoadOlder(TARGET));
  }

  @Test
  void loadsAPageOffTheSubscribingThreadOldestFirstAndAdvancesTheCursor() throws Exception {
    AtomicBoolean fetchedOnEdt = new AtomicBoolean(true);
    when(repo.fetchOlderRows(SERVER, CHANNEL, 2000L, 2L, 2))
        .thenAnswer(
            inv -> {
              fetchedOnEdt.set(SwingUtilities.isEventDispatchThread());
              return List.of(row(1L, 1000L, "b"), row(0L, 500L, "a"));
            });
    when(repo.hasOlderRows(SERVER, CHANNEL, 500L, 0L)).thenReturn(true);

    CompletableFuture<LoadOlderResult> reply = new CompletableFuture<>();
    SwingUtilities.invokeAndWait(
        () -> {
          var unused = service.loadOlder(TARGET, 2).subscribe(reply::complete);
        });
    LoadOlderResult page = reply.get(5, TimeUnit.SECONDS);

    assertFalse(fetchedOnEdt.get());
    assertEquals(
        List.of("a", "b"), page.linesOldestFirst().stream().map(HistoryLine::text).toList());
    assertEquals(new LogCursor(500L, 0L), page.newOldestCursor());
    assertTrue(page.hasMore());
    assertTrue(service.canLoadOlder(TARGET));
  }

  @Test
  void repositoryFailureYieldsRetryablePageAndReleasesTheInFlightGuard() {
    when(repo.fetchOlderRows(SERVER, CHANNEL, 2000L, 2L, 2))
        .thenThrow(new IllegalStateException("db closed"));

    LoadOlderResult page = service.loadOlder(TARGET, 2).blockingGet();

    assertTrue(page.linesOldestFirst().isEmpty());
    assertEquals(PREFILL_CURSOR, page.newOldestCursor());
    assertTrue(page.hasMore());
    assertTrue(service.canLoadOlder(TARGET));
  }

  @Test
  void loadIsRefusedAsRetryableWhileAnotherIsInFlight() throws Exception {
    CountDownLatch fetchStarted = new CountDownLatch(1);
    CountDownLatch releaseFetch = new CountDownLatch(1);
    when(repo.fetchOlderRows(SERVER, CHANNEL, 2000L, 2L, 2))
        .thenAnswer(
            inv -> {
              fetchStarted.countDown();
              releaseFetch.await(5, TimeUnit.SECONDS);
              return List.of(row(1L, 1000L, "b"), row(0L, 500L, "a"));
            });
    when(repo.hasOlderRows(SERVER, CHANNEL, 500L, 0L)).thenReturn(true);

    var first = service.loadOlder(TARGET, 2).test();
    assertTrue(fetchStarted.await(5, TimeUnit.SECONDS));
    assertFalse(service.canLoadOlder(TARGET));
    LoadOlderResult second = service.loadOlder(TARGET, 2).blockingGet();

    assertTrue(second.linesOldestFirst().isEmpty());
    assertEquals(PREFILL_CURSOR, second.newOldestCursor());
    assertTrue(second.hasMore());

    releaseFetch.countDown();
    first.awaitDone(5, TimeUnit.SECONDS).assertValueCount(1);
    verify(repo, times(1)).fetchOlderRows(SERVER, CHANNEL, 2000L, 2L, 2);
  }

  @Test
  void pagingControlRendersTheLoadedPageOnTheEdt() throws Exception {
    when(repo.fetchOlderRows(SERVER, CHANNEL, 2000L, 2L, 2))
        .thenReturn(List.of(row(1L, 1000L, "b"), row(0L, 500L, "a")));
    when(repo.hasOlderRows(SERVER, CHANNEL, 500L, 0L)).thenReturn(true);
    CompletableFuture<Boolean> batchBegunOnEdt = new CompletableFuture<>();
    doAnswer(
            inv -> {
              batchBegunOnEdt.complete(SwingUtilities.isEventDispatchThread());
              return null;
            })
        .when(transcripts)
        .beginHistoryInsertBatch(TARGET);
    CompletableFuture<Void> batchEnded = new CompletableFuture<>();
    doAnswer(
            inv -> {
              batchEnded.complete(null);
              return null;
            })
        .when(transcripts)
        .endHistoryInsertBatch(TARGET);

    AtomicBoolean accepted = new AtomicBoolean();
    SwingUtilities.invokeAndWait(() -> accepted.set(pagingControlHandler.getAsBoolean()));

    assertTrue(accepted.get());
    assertTrue(batchBegunOnEdt.get(5, TimeUnit.SECONDS));
    batchEnded.get(5, TimeUnit.SECONDS);
    verify(transcripts).setLoadOlderMessagesControlState(TARGET, LoadOlderControlState.LOADING);
    verify(transcripts)
        .insertChatFromHistoryAt(
            eq(TARGET), anyInt(), eq("nick"), eq("a"), eq(false), eq(500L), any(), any());
    verify(transcripts)
        .insertChatFromHistoryAt(
            eq(TARGET), anyInt(), eq("nick"), eq("b"), eq(false), eq(1000L), any(), any());
  }

  private void flushWorkerThenEdt() throws Exception {
    worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
    SwingUtilities.invokeAndWait(() -> {});
  }

  private static LogRow row(long id, long tsEpochMs, String text) {
    return new LogRow(
        id,
        new LogLine(
            SERVER,
            CHANNEL,
            tsEpochMs,
            LogDirection.IN,
            LogKind.CHAT,
            "nick",
            text,
            false,
            false,
            null));
  }
}

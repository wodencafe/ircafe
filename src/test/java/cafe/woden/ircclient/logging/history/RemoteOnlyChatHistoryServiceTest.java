package cafe.woden.ircclient.logging.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.Ircv3ChatHistoryFeatureSupport;
import cafe.woden.ircclient.irc.ChatHistoryEntry;
import cafe.woden.ircclient.irc.IrcClientService;
import cafe.woden.ircclient.irc.adapter.IrcChatHistoryPortAdapter;
import cafe.woden.ircclient.irc.adapter.IrcCurrentNickPortAdapter;
import cafe.woden.ircclient.irc.playback.IrcBouncerPlaybackPort;
import cafe.woden.ircclient.model.LogDirection;
import cafe.woden.ircclient.model.TargetRef;
import io.reactivex.rxjava3.core.Completable;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import javax.swing.SwingUtilities;
import javax.swing.text.DefaultStyledDocument;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class RemoteOnlyChatHistoryServiceTest {

  private final IrcClientService irc = mock(IrcClientService.class);
  private final IrcBouncerPlaybackPort bouncerPlayback = mock(IrcBouncerPlaybackPort.class);
  private final ChatHistoryBatchBus batchBus = mock(ChatHistoryBatchBus.class);
  private final ChatHistoryTranscriptPort transcripts = mock(ChatHistoryTranscriptPort.class);
  private final Ircv3ChatHistoryFeatureSupport chatHistoryFeatureSupport =
      mock(Ircv3ChatHistoryFeatureSupport.class);
  private final ExecutorService exec = mock(ExecutorService.class);

  @Test
  void canReloadRecentUsesRemoteHistoryAvailabilitySupport() {
    RemoteOnlyChatHistoryService service =
        new RemoteOnlyChatHistoryService(
            new IrcChatHistoryPortAdapter(irc),
            new IrcCurrentNickPortAdapter(irc),
            bouncerPlayback,
            batchBus,
            null,
            transcripts,
            chatHistoryFeatureSupport,
            exec);
    TargetRef chan = new TargetRef("libera", "#ircafe");
    when(chatHistoryFeatureSupport.isRemoteHistoryAvailable("libera")).thenReturn(true);

    assertTrue(service.canReloadRecent(chan));
    assertFalse(service.canReloadRecent(new TargetRef("libera", "status")));
  }

  @Test
  void canLoadOlderUsesRemoteHistoryAvailabilitySupport() throws Exception {
    RemoteOnlyChatHistoryService service =
        new RemoteOnlyChatHistoryService(
            new IrcChatHistoryPortAdapter(irc),
            new IrcCurrentNickPortAdapter(irc),
            bouncerPlayback,
            batchBus,
            null,
            transcripts,
            chatHistoryFeatureSupport,
            exec);
    TargetRef chan = new TargetRef("libera", "#ircafe");
    DefaultStyledDocument doc = new DefaultStyledDocument();
    doc.insertString(0, "hello", null);

    when(chatHistoryFeatureSupport.isRemoteHistoryAvailable("libera")).thenReturn(true);
    when(transcripts.document(chan)).thenReturn(doc);

    assertTrue(service.canLoadOlder(chan));
  }

  @Test
  void pagesHistoryOffEdtAndPreservesOrderingDirectionAndCursor() throws Exception {
    ExecutorService worker = Executors.newSingleThreadExecutor();
    try {
      RemoteOnlyChatHistoryService service =
          new RemoteOnlyChatHistoryService(
              new IrcChatHistoryPortAdapter(irc),
              new IrcCurrentNickPortAdapter(irc),
              bouncerPlayback,
              batchBus,
              null,
              transcripts,
              chatHistoryFeatureSupport,
              worker);
      TargetRef target = new TargetRef("libera", "#ircafe");
      when(transcripts.earliestTimestampEpochMs(target)).thenReturn(OptionalLong.of(3000L));
      when(irc.currentNick("libera")).thenReturn(Optional.of("ALICE"));
      when(chatHistoryFeatureSupport.isAvailable("libera")).thenReturn(true);
      var firstBatch = new CompletableFuture<ChatHistoryBatchBus.BatchEvent>();
      var lastBatch = new CompletableFuture<ChatHistoryBatchBus.BatchEvent>();
      when(batchBus.awaitNext(eq("libera"), eq("#ircafe"), any()))
          .thenReturn(firstBatch, lastBatch);
      AtomicBoolean sentOnEdt = new AtomicBoolean(true);
      when(irc.requestChatHistoryBefore("libera", "#ircafe", 3000L, 2))
          .thenReturn(
              Completable.fromAction(
                  () -> {
                    sentOnEdt.set(SwingUtilities.isEventDispatchThread());
                    firstBatch.complete(
                        new ChatHistoryBatchBus.BatchEvent(
                            "libera",
                            "#ircafe",
                            "batch-1",
                            List.of(
                                new ChatHistoryEntry(
                                    Instant.ofEpochMilli(2000L),
                                    ChatHistoryEntry.Kind.PRIVMSG,
                                    "#ircafe",
                                    "bob",
                                    "newer"),
                                new ChatHistoryEntry(
                                    Instant.ofEpochMilli(1000L),
                                    ChatHistoryEntry.Kind.PRIVMSG,
                                    "#ircafe",
                                    "alice",
                                    "older")),
                            1000L,
                            2000L));
                  }));
      when(irc.requestChatHistoryBefore("libera", "#ircafe", 999L, 2))
          .thenReturn(
              Completable.fromAction(
                  () ->
                      lastBatch.complete(
                          new ChatHistoryBatchBus.BatchEvent(
                              "libera", "#ircafe", "batch-2", List.of(), 0, 0))));

      LoadOlderResult first = loadFromEdt(service, target);
      assertFalse(sentOnEdt.get());
      assertEquals(
          List.of("older", "newer"),
          first.linesOldestFirst().stream().map(line -> line.text()).toList());
      assertEquals(
          List.of(LogDirection.OUT, LogDirection.IN),
          first.linesOldestFirst().stream().map(line -> line.direction()).toList());
      assertEquals(new LogCursor(999L, 0), first.newOldestCursor());
      assertTrue(first.hasMore());
      var order = inOrder(batchBus, irc);
      order.verify(batchBus).awaitNext(eq("libera"), eq("#ircafe"), any());
      order.verify(irc).requestChatHistoryBefore("libera", "#ircafe", 3000L, 2);

      worker.submit(() -> {}).get(3, TimeUnit.SECONDS);
      LoadOlderResult last = loadFromEdt(service, target);
      assertTrue(last.linesOldestFirst().isEmpty());
      assertFalse(last.hasMore());
      assertEquals(new LogCursor(999L, 0), last.newOldestCursor());
    } finally {
      worker.shutdownNow();
      worker.awaitTermination(3, TimeUnit.SECONDS);
    }
  }

  @Test
  void nothingIsFetchedUntilTheLoadIsSubscribed() {
    RemoteOnlyChatHistoryService service = newService(exec);
    TargetRef target = new TargetRef("libera", "#ircafe");

    var neverSubscribed = service.loadOlder(target, 2);

    verify(exec, never()).execute(any());

    // The unsubscribed load must not have taken the in-flight guard either.
    service.loadOlder(target, 2).test();
    verify(exec, times(1)).execute(any());
  }

  @Test
  void loadIsRefusedAsRetryableWhileAnotherIsInFlight() {
    // The mocked executor never runs the task, so the first load stays in flight.
    RemoteOnlyChatHistoryService service = newService(exec);
    TargetRef target = new TargetRef("libera", "#ircafe");

    var first = service.loadOlder(target, 2).test();
    LoadOlderResult second = service.loadOlder(target, 2).blockingGet();

    first.assertNotComplete();
    assertTrue(second.linesOldestFirst().isEmpty());
    assertTrue(second.hasMore());
    verify(exec, times(1)).execute(any());
  }

  @Test
  void failedFetchYieldsRetryablePageAndReleasesTheInFlightGuard() throws Exception {
    ExecutorService worker = Executors.newSingleThreadExecutor();
    try {
      RemoteOnlyChatHistoryService service = newService(worker);
      TargetRef target = new TargetRef("libera", "#ircafe");
      when(transcripts.earliestTimestampEpochMs(target))
          .thenThrow(new IllegalStateException("transcript unavailable"));

      LoadOlderResult failed = service.loadOlder(target, 2).blockingGet();

      assertTrue(failed.linesOldestFirst().isEmpty());
      assertTrue(failed.hasMore());

      // With the guard released the next load runs; no history source is available, so it ends.
      doReturn(OptionalLong.empty()).when(transcripts).earliestTimestampEpochMs(target);
      LoadOlderResult next = service.loadOlder(target, 2).blockingGet();

      assertTrue(next.linesOldestFirst().isEmpty());
      assertFalse(next.hasMore());
    } finally {
      worker.shutdownNow();
      worker.awaitTermination(3, TimeUnit.SECONDS);
    }
  }

  @Test
  void executorRefusalSurfacesAsAnErrorAndReleasesTheInFlightGuard() {
    RemoteOnlyChatHistoryService service = newService(exec);
    TargetRef target = new TargetRef("libera", "#ircafe");
    doThrow(new RejectedExecutionException("shut down")).doNothing().when(exec).execute(any());

    service.loadOlder(target, 2).test().assertError(RejectedExecutionException.class);
    service.loadOlder(target, 2).test().assertNotComplete();

    verify(exec, times(2)).execute(any());
  }

  @Test
  void pagingControlRendersTheLoadedPageOnTheEdt() throws Exception {
    ExecutorService worker = Executors.newSingleThreadExecutor();
    try {
      RemoteOnlyChatHistoryService service = newService(worker);
      TargetRef target = new TargetRef("libera", "#ircafe");
      DefaultStyledDocument doc = new DefaultStyledDocument();
      doc.insertString(0, "hello", null);
      when(transcripts.document(target)).thenReturn(doc);
      when(chatHistoryFeatureSupport.isRemoteHistoryAvailable("libera")).thenReturn(true);
      AtomicBoolean fetchedOnEdt = new AtomicBoolean(true);
      when(transcripts.earliestTimestampEpochMs(target))
          .thenAnswer(
              inv -> {
                fetchedOnEdt.set(SwingUtilities.isEventDispatchThread());
                return OptionalLong.empty();
              });
      CompletableFuture<Boolean> batchBegunOnEdt = new CompletableFuture<>();
      doAnswer(
              inv -> {
                batchBegunOnEdt.complete(SwingUtilities.isEventDispatchThread());
                return null;
              })
          .when(transcripts)
          .beginHistoryInsertBatch(target);
      CompletableFuture<Void> batchEnded = new CompletableFuture<>();
      doAnswer(
              inv -> {
                batchEnded.complete(null);
                return null;
              })
          .when(transcripts)
          .endHistoryInsertBatch(target);

      service.onTargetSelected(target);
      SwingUtilities.invokeAndWait(() -> {});
      ArgumentCaptor<BooleanSupplier> handler = ArgumentCaptor.forClass(BooleanSupplier.class);
      verify(transcripts).setLoadOlderMessagesControlHandler(eq(target), handler.capture());

      AtomicBoolean accepted = new AtomicBoolean();
      SwingUtilities.invokeAndWait(() -> accepted.set(handler.getValue().getAsBoolean()));

      assertTrue(accepted.get());
      assertTrue(batchBegunOnEdt.get(5, TimeUnit.SECONDS));
      batchEnded.get(5, TimeUnit.SECONDS);
      assertFalse(fetchedOnEdt.get());
      verify(transcripts).setLoadOlderMessagesControlState(target, LoadOlderControlState.LOADING);
      verify(transcripts).setLoadOlderMessagesControlState(target, LoadOlderControlState.EXHAUSTED);
    } finally {
      worker.shutdownNow();
      worker.awaitTermination(3, TimeUnit.SECONDS);
    }
  }

  private RemoteOnlyChatHistoryService newService(ExecutorService executor) {
    return new RemoteOnlyChatHistoryService(
        new IrcChatHistoryPortAdapter(irc),
        new IrcCurrentNickPortAdapter(irc),
        bouncerPlayback,
        batchBus,
        null,
        transcripts,
        chatHistoryFeatureSupport,
        executor);
  }

  /** Subscribes on the EDT, as the paging control does, and waits for the page. */
  private static LoadOlderResult loadFromEdt(RemoteOnlyChatHistoryService service, TargetRef target)
      throws Exception {
    CompletableFuture<LoadOlderResult> reply = new CompletableFuture<>();
    SwingUtilities.invokeAndWait(
        () -> {
          var unused = service.loadOlder(target, 2).subscribe(reply::complete);
        });
    return reply.get(5, TimeUnit.SECONDS);
  }
}

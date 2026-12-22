package cafe.woden.ircclient.ui.chat.transcript.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.logging.history.ChatHistoryService;
import cafe.woden.ircclient.logging.history.ChatHistoryTranscriptPort;
import cafe.woden.ircclient.logging.history.HistoryLine;
import cafe.woden.ircclient.logging.history.LoadOlderControlState;
import cafe.woden.ircclient.logging.history.LoadOlderResult;
import cafe.woden.ircclient.logging.history.LogCursor;
import cafe.woden.ircclient.model.LogKind;
import cafe.woden.ircclient.model.TargetRef;
import io.reactivex.rxjava3.core.Single;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OlderHistoryPagerTest {

  private static final TargetRef TARGET = new TargetRef("libera", "#ircafe");

  private final ChatHistoryTranscriptPort transcripts = mock(ChatHistoryTranscriptPort.class);
  private final OlderHistoryPager pager = new OlderHistoryPager(transcripts);

  /** Texts in the order the pager inserted them, with the offset each was inserted at. */
  private final List<String> insertions = Collections.synchronizedList(new ArrayList<>());

  private final CompletableFuture<Void> batchEnded = new CompletableFuture<>();

  @BeforeEach
  void recordInsertionsAndBatchEnd() {
    when(transcripts.insertChatFromHistoryAt(
            eq(TARGET), anyInt(), anyString(), anyString(), anyBoolean(), anyLong(), any(), any()))
        .thenAnswer(
            inv -> {
              int insertAt = inv.getArgument(1);
              String text = inv.getArgument(3);
              insertions.add(text + "@" + insertAt);
              // Each inserted line occupies ten document positions.
              return insertAt + 10;
            });
    doAnswer(
            inv -> {
              batchEnded.complete(null);
              return null;
            })
        .when(transcripts)
        .endHistoryInsertBatch(TARGET);
  }

  @Test
  void declinesWithoutTouchingTheTranscriptWhenPagingIsNotPossible() throws Exception {
    FakeHistory history = new FakeHistory(false, page(true));

    assertFalse(click(history, null));

    assertEquals(0, history.loads.get());
    verifyNoInteractions(transcripts);
  }

  @Test
  void requestsTheConfiguredPageSize() throws Exception {
    when(transcripts.chatHistoryPageSize()).thenReturn(40);
    FakeHistory history = new FakeHistory(true, page(true));

    assertTrue(click(history, null));
    batchEnded.get(5, TimeUnit.SECONDS);

    assertEquals(40, history.requestedLimit);
  }

  @Test
  void requestsTheFallbackPageSizeWhenTheConfiguredOneCannotBeRead() throws Exception {
    when(transcripts.chatHistoryPageSize()).thenThrow(new IllegalStateException("no settings"));
    FakeHistory history = new FakeHistory(true, page(true));

    assertTrue(click(history, null));
    batchEnded.get(5, TimeUnit.SECONDS);

    assertEquals(75, history.requestedLimit);
  }

  @Test
  void prependsNewestFirstAtAFixedOffsetAcrossChunksAndLeavesTheControlReady() throws Exception {
    when(transcripts.loadOlderInsertOffset(TARGET)).thenReturn(7);
    when(transcripts.chatHistoryLoadOlderChunkSize()).thenReturn(1);
    FakeHistory history = new FakeHistory(true, page(true, "a", "b", "c"));

    assertTrue(click(history, null));
    batchEnded.get(5, TimeUnit.SECONDS);

    // One line per chunk, newest first, always at the same prepend point: the transcript ends up
    // chronological (a, b, c) while the reader sees the nearest lines appear first.
    assertEquals(List.of("c@7", "b@7", "a@7"), insertions);
    var order = org.mockito.Mockito.inOrder(transcripts);
    order
        .verify(transcripts)
        .setLoadOlderMessagesControlState(TARGET, LoadOlderControlState.LOADING);
    order.verify(transcripts).beginHistoryInsertBatch(TARGET);
    order.verify(transcripts).setLoadOlderMessagesControlState(TARGET, LoadOlderControlState.READY);
    order.verify(transcripts).endHistoryInsertBatch(TARGET);
    verify(transcripts, never()).ensureHistoryDivider(any(), anyInt(), anyString());
  }

  @Test
  void marksTheControlExhaustedWhenThePageWasTheLast() throws Exception {
    FakeHistory history = new FakeHistory(true, page(false, "a"));

    assertTrue(click(history, null));
    batchEnded.get(5, TimeUnit.SECONDS);

    verify(transcripts).setLoadOlderMessagesControlState(TARGET, LoadOlderControlState.EXHAUSTED);
  }

  @Test
  void leavesTheRequestedDividerJustBelowThePrependedLines() throws Exception {
    when(transcripts.loadOlderInsertOffset(TARGET)).thenReturn(7);
    FakeHistory history = new FakeHistory(true, page(true, "a", "b"));

    assertTrue(click(history, "Earlier messages"));
    batchEnded.get(5, TimeUnit.SECONDS);

    // Two lines of ten positions each were inserted at offset 7.
    verify(transcripts).ensureHistoryDivider(TARGET, 27, "Earlier messages");
  }

  @Test
  void leavesNoDividerForAnEmptyPage() throws Exception {
    FakeHistory history = new FakeHistory(true, page(false));

    assertTrue(click(history, "Earlier messages"));
    batchEnded.get(5, TimeUnit.SECONDS);

    verify(transcripts, never()).ensureHistoryDivider(any(), anyInt(), anyString());
  }

  @Test
  void rendersOnTheEdtEvenWhenThePageArrivesOnAnotherThread() throws Exception {
    AtomicBoolean insertedOnEdt = new AtomicBoolean();
    when(transcripts.insertChatFromHistoryAt(
            eq(TARGET), anyInt(), anyString(), anyString(), anyBoolean(), anyLong(), any(), any()))
        .thenAnswer(
            inv -> {
              insertedOnEdt.set(SwingUtilities.isEventDispatchThread());
              return 0;
            });
    FakeHistory history = new FakeHistory(true, page(true, "a"));

    assertTrue(click(history, null));
    batchEnded.get(5, TimeUnit.SECONDS);

    assertTrue(insertedOnEdt.get());
  }

  @Test
  void aLoadThatFailsLeavesTheControlReadyForARetry() throws Exception {
    FakeHistory history = new FakeHistory(true, null);

    assertTrue(click(history, null));
    batchEnded.get(5, TimeUnit.SECONDS);

    verify(transcripts).setLoadOlderMessagesControlState(TARGET, LoadOlderControlState.READY);
    verify(transcripts, never()).beginHistoryInsertBatch(any());
  }

  @Test
  void aTranscriptThatCannotStartABatchLeavesTheControlReadyForARetry() throws Exception {
    doThrow(new IllegalStateException("closed")).when(transcripts).beginHistoryInsertBatch(TARGET);
    FakeHistory history = new FakeHistory(true, page(true, "a"));

    assertTrue(click(history, null));
    batchEnded.get(5, TimeUnit.SECONDS);

    verify(transcripts).setLoadOlderMessagesControlState(TARGET, LoadOlderControlState.READY);
    assertTrue(insertions.isEmpty());
  }

  /** Clicks the paging control on the EDT, as the transcript does. */
  private boolean click(ChatHistoryService history, String dividerLabel) throws Exception {
    AtomicBoolean accepted = new AtomicBoolean();
    SwingUtilities.invokeAndWait(
        () -> accepted.set(pager.handler(history, TARGET, null, 75, dividerLabel).getAsBoolean()));
    return accepted.get();
  }

  private static LoadOlderResult page(boolean hasMore, String... textsOldestFirst) {
    List<HistoryLine> lines = new ArrayList<>();
    long ts = 1000L;
    for (String text : textsOldestFirst) {
      lines.add(new HistoryLine(LogKind.CHAT, "nick", text, false, ts++, ""));
    }
    return new LoadOlderResult(lines, new LogCursor(1L, 1L), hasMore);
  }

  /** A history service that answers from a worker thread, or fails when given no page. */
  private static final class FakeHistory implements ChatHistoryService {
    private final boolean canLoadOlder;
    private final LoadOlderResult page;
    private final AtomicInteger loads = new AtomicInteger();
    private volatile int requestedLimit;

    FakeHistory(boolean canLoadOlder, LoadOlderResult page) {
      this.canLoadOlder = canLoadOlder;
      this.page = page;
    }

    @Override
    public void onTargetSelected(TargetRef target) {}

    @Override
    public boolean isEnabled() {
      return true;
    }

    @Override
    public boolean canLoadOlder(TargetRef target) {
      return canLoadOlder;
    }

    @Override
    public Single<LoadOlderResult> loadOlder(TargetRef target, int limit) {
      return Single.<LoadOlderResult>create(
          emitter -> {
            loads.incrementAndGet();
            requestedLimit = limit;
            Thread.ofPlatform()
                .start(
                    () -> {
                      if (page == null) {
                        emitter.onError(new IllegalStateException("executor shut down"));
                      } else {
                        emitter.onSuccess(page);
                      }
                    });
          });
    }

    @Override
    public void reset(TargetRef target) {}
  }
}

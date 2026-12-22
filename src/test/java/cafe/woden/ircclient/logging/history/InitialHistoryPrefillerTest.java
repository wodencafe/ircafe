package cafe.woden.ircclient.logging.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.logging.LogLine;
import cafe.woden.ircclient.model.LogDirection;
import cafe.woden.ircclient.model.LogKind;
import cafe.woden.ircclient.model.TargetRef;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class InitialHistoryPrefillerTest {

  private static final TargetRef TARGET = new TargetRef("libera", "#ircafe");

  /** 2026-02-16T00:00:00Z, so the divider date is stable whatever the lines' order. */
  private static final long DAY_START_MS = 1_771_200_000_000L;

  private final ChatHistoryTranscriptPort transcripts = mock(ChatHistoryTranscriptPort.class);
  private final ChatHistoryService history = mock(ChatHistoryService.class);
  private final InitialHistoryPrefiller prefiller =
      new InitialHistoryPrefiller(transcripts, new OlderHistoryPager(transcripts));

  /** Texts in the order they were inserted, with the offset each was inserted at. */
  private final List<String> insertions = Collections.synchronizedList(new ArrayList<>());

  private final List<Boolean> insertedOnEdt = Collections.synchronizedList(new ArrayList<>());

  @BeforeEach
  void recordInsertions() {
    when(transcripts.insertChatFromHistoryAt(
            eq(TARGET), anyInt(), anyString(), anyString(), anyBoolean(), anyLong(), any(), any()))
        .thenAnswer(
            inv -> {
              int insertAt = inv.getArgument(1);
              String text = inv.getArgument(3);
              insertions.add(text + "@" + insertAt);
              insertedOnEdt.add(SwingUtilities.isEventDispatchThread());
              // Each inserted line occupies ten document positions.
              return insertAt + 10;
            });
  }

  @Test
  void nothingIsRenderedUntilThePrefillIsSubscribed() throws Exception {
    var neverSubscribed = prefiller.prefill(history, TARGET, lines(2), false, 200);

    SwingUtilities.invokeAndWait(() -> {});

    verifyNoInteractions(transcripts);
  }

  @Test
  void insertsASmallSliceOldestFirstInOneBatchOnTheEdt() throws Exception {
    assertTrue(prefillAndWait(lines(3), false));

    assertEquals(List.of("line-0@0", "line-1@10", "line-2@20"), insertions);
    assertEquals(List.of(true, true, true), insertedOnEdt);
    var order = inOrder(transcripts);
    order.verify(transcripts).beginHistoryInsertBatch(TARGET, true);
    order.verify(transcripts).endHistoryInsertBatch(TARGET);
  }

  @Test
  void withoutOlderHistoryNoPagingControlIsCreated() throws Exception {
    assertTrue(prefillAndWait(lines(2), false));

    verify(transcripts, never()).ensureLoadOlderMessagesControl(any());
    verify(transcripts, never()).setLoadOlderMessagesControlHandler(any(), any());
    verify(transcripts, never()).loadOlderInsertOffset(any());
  }

  @Test
  void withOlderHistoryThePagingControlGoesInFirstAndTheSliceLandsBelowIt() throws Exception {
    when(transcripts.loadOlderInsertOffset(TARGET)).thenReturn(4);

    assertTrue(prefillAndWait(lines(2), true));

    assertEquals(List.of("line-0@4", "line-1@14"), insertions);
    var order = inOrder(transcripts);
    order.verify(transcripts).setLoadOlderMessagesControlState(TARGET, LoadOlderControlState.READY);
    order
        .verify(transcripts)
        .setLoadOlderMessagesControlHandler(eq(TARGET), any(BooleanSupplier.class));
    order.verify(transcripts).loadOlderInsertOffset(TARGET);
    order.verify(transcripts).beginHistoryInsertBatch(TARGET, true);
  }

  @Test
  void placesADatedDividerBelowTheSliceWhenLiveContentFollowsIt() throws Exception {
    when(transcripts.hasContentAfterOffset(TARGET, 20)).thenReturn(true);

    assertTrue(prefillAndWait(lines(2), false));

    verify(transcripts).ensureHistoryDivider(eq(TARGET), eq(20), contains("History — "));
    verify(transcripts, never()).markHistoryDividerPending(any(), anyString());
  }

  @Test
  void defersTheDividerWhenNothingFollowsTheSliceYet() throws Exception {
    assertTrue(prefillAndWait(lines(2), false));

    verify(transcripts).markHistoryDividerPending(eq(TARGET), contains("History — "));
    verify(transcripts, never()).ensureHistoryDivider(any(), anyInt(), anyString());
  }

  @Test
  void anEmptySliceCompletesWithoutADivider() throws Exception {
    assertTrue(prefillAndWait(lines(0), false));

    verify(transcripts, never()).markHistoryDividerPending(any(), anyString());
    verify(transcripts, never()).ensureHistoryDivider(any(), anyInt(), anyString());
    verify(transcripts).endHistoryInsertBatch(TARGET);
  }

  @Test
  void spreadsALargeSliceOverChunksAndStillInsertsEveryLineInOrder() throws Exception {
    when(transcripts.chatHistoryLoadOlderChunkSize()).thenReturn(40);
    when(transcripts.hasContentAfterOffset(TARGET, 1500)).thenReturn(true);

    assertTrue(prefillAndWait(lines(150), false));

    List<String> expected = new ArrayList<>();
    for (int i = 0; i < 150; i++) expected.add("line-" + i + "@" + (i * 10));
    assertEquals(expected, insertions);
    assertTrue(insertedOnEdt.stream().allMatch(Boolean::booleanValue));
    verify(transcripts).ensureHistoryDivider(eq(TARGET), eq(1500), contains("History — "));
    verify(transcripts).beginHistoryInsertBatch(TARGET, true);
    verify(transcripts).endHistoryInsertBatch(TARGET);
  }

  @Test
  void aRenderingFailureIsSignalledAndStillClosesTheBatch() throws Exception {
    when(transcripts.insertChatFromHistoryAt(
            eq(TARGET), anyInt(), anyString(), eq("line-1"), anyBoolean(), anyLong(), any(), any()))
        .thenThrow(new IllegalStateException("document closed"));

    ExecutionException failure =
        org.junit.jupiter.api.Assertions.assertThrows(
            ExecutionException.class, () -> prefillAndWait(lines(3), false));

    assertEquals("document closed", failure.getCause().getMessage());
    verify(transcripts).endHistoryInsertBatch(TARGET);
    verify(transcripts, never()).markHistoryDividerPending(any(), anyString());
  }

  @Test
  void aTranscriptThatCannotStartABatchIsSignalledAsAFailure() {
    doThrow(new IllegalStateException("closed"))
        .when(transcripts)
        .beginHistoryInsertBatch(TARGET, true);

    org.junit.jupiter.api.Assertions.assertThrows(
        ExecutionException.class, () -> prefillAndWait(lines(1), false));

    assertTrue(insertions.isEmpty());
  }

  /**
   * Subscribes off the EDT, as the history worker does; returns whether it completed on the EDT.
   */
  private boolean prefillAndWait(List<LogLine> lines, boolean hasMore) throws Exception {
    CompletableFuture<Boolean> completedOnEdt = new CompletableFuture<>();
    var unused =
        prefiller
            .prefill(history, TARGET, lines, hasMore, 200)
            .subscribe(
                () -> completedOnEdt.complete(SwingUtilities.isEventDispatchThread()),
                completedOnEdt::completeExceptionally);
    boolean onEdt = completedOnEdt.get(10, TimeUnit.SECONDS);
    // Let the EDT finish the pass that signalled completion (it closes the batch afterwards).
    SwingUtilities.invokeAndWait(() -> {});
    return onEdt;
  }

  private static List<LogLine> lines(int count) {
    List<LogLine> lines = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      lines.add(
          new LogLine(
              "libera",
              "#ircafe",
              DAY_START_MS + i,
              LogDirection.IN,
              LogKind.CHAT,
              "nick",
              "line-" + i,
              false,
              false,
              null));
    }
    return lines;
  }
}

package cafe.woden.ircclient.ui.chat.transcript.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.logging.history.ChatHistoryService;
import cafe.woden.ircclient.logging.history.ChatHistoryTranscriptPort;
import cafe.woden.ircclient.logging.history.HistoryLine;
import cafe.woden.ircclient.logging.history.LoadOlderControlState;
import cafe.woden.ircclient.model.LogKind;
import cafe.woden.ircclient.model.TargetRef;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ChatHistoryReplayAdapterTest {

  private static final TargetRef TARGET = new TargetRef("libera", "#ircafe");

  private final ChatHistoryTranscriptPort transcripts = mock(ChatHistoryTranscriptPort.class);
  private final ChatHistoryReplayAdapter replayAdapter =
      HistoryReplayTestSupport.replayAdapterFor(transcripts);

  /** What happened on the transcript, in order. */
  private final List<String> events = Collections.synchronizedList(new ArrayList<>());

  private final List<Boolean> insertedOnEdt = Collections.synchronizedList(new ArrayList<>());

  @BeforeEach
  void recordInsertions() {
    when(transcripts.insertChatFromHistoryAt(
            eq(TARGET), anyInt(), anyString(), anyString(), anyBoolean(), anyLong(), any(), any()))
        .thenAnswer(
            inv -> {
              int insertAt = inv.getArgument(1);
              String text = inv.getArgument(3);
              events.add(text + "@" + insertAt);
              insertedOnEdt.add(SwingUtilities.isEventDispatchThread());
              // Each inserted line occupies ten document positions.
              return insertAt + 10;
            });
  }

  @Test
  void rendersAReloadedSliceOldestFirstBelowThePagingControlWithItsDivider() throws Exception {
    when(transcripts.loadOlderInsertOffset(TARGET))
        .thenAnswer(
            inv -> {
              events.add("offset-read");
              return 4;
            });

    replayAdapter.renderReloaded(
        TARGET, lines("a", "b"), true, "Earlier messages", () -> events.add("control-prepared"));
    flushEdt();

    // The control is prepared inside the batch and before the insert point is read, so the slice
    // lands below it.
    assertEquals(List.of("control-prepared", "offset-read", "a@4", "b@14"), events);
    assertEquals(List.of(true, true), insertedOnEdt);
    var order = inOrder(transcripts);
    order.verify(transcripts).beginHistoryInsertBatch(TARGET);
    order.verify(transcripts).ensureHistoryDivider(TARGET, 24, "Earlier messages");
    order.verify(transcripts).setLoadOlderMessagesControlState(TARGET, LoadOlderControlState.READY);
    order.verify(transcripts).endHistoryInsertBatch(TARGET);
  }

  @Test
  void marksThePagingControlExhaustedWhenTheReloadedSliceWasEverything() throws Exception {
    replayAdapter.renderReloaded(TARGET, lines("a"), false, "Earlier messages", () -> {});
    flushEdt();

    verify(transcripts).setLoadOlderMessagesControlState(TARGET, LoadOlderControlState.EXHAUSTED);
  }

  @Test
  void anEmptyReloadedSliceLeavesTheTranscriptAndControlUntouched() throws Exception {
    replayAdapter.renderReloaded(
        TARGET, List.of(), true, "Earlier messages", () -> events.add("control-prepared"));
    flushEdt();

    assertTrue(events.isEmpty());
    verify(transcripts).endHistoryInsertBatch(TARGET);
    verifyNoMoreInteractions(transcripts);
  }

  @Test
  void aFailingControlPreparationDoesNotStopTheSliceFromRendering() throws Exception {
    replayAdapter.renderReloaded(
        TARGET,
        lines("a"),
        true,
        "Earlier messages",
        () -> {
          throw new IllegalStateException("control unavailable");
        });
    flushEdt();

    assertEquals(List.of("a@0"), events);
    verify(transcripts).endHistoryInsertBatch(TARGET);
  }

  @Test
  void installsThePagingHandlerOnTheTargetsControl() {
    ChatHistoryService history = mock(ChatHistoryService.class);

    replayAdapter.installOlderHistoryPaging(history, TARGET, 75, "Earlier messages");

    verify(transcripts).ensureLoadOlderMessagesControl(TARGET);
    verify(transcripts).setLoadOlderMessagesControlHandler(eq(TARGET), any(BooleanSupplier.class));
    verify(transcripts, never()).setLoadOlderMessagesControlState(any(), any());
  }

  private static List<HistoryLine> lines(String... textsOldestFirst) {
    List<HistoryLine> lines = new ArrayList<>();
    long ts = 1000L;
    for (String text : textsOldestFirst) {
      lines.add(new HistoryLine(LogKind.CHAT, "nick", text, false, ts++, ""));
    }
    return lines;
  }

  private static void flushEdt() throws Exception {
    SwingUtilities.invokeAndWait(() -> {});
  }
}

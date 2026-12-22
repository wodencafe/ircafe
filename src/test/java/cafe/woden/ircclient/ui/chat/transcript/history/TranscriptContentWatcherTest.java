package cafe.woden.ircclient.ui.chat.transcript.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.logging.history.ChatHistoryTranscriptPort;
import cafe.woden.ircclient.model.TargetRef;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import javax.swing.text.DefaultStyledDocument;
import org.junit.jupiter.api.Test;

class TranscriptContentWatcherTest {

  private static final TargetRef TARGET = new TargetRef("libera", "#ircafe");

  private final ChatHistoryTranscriptPort transcripts = mock(ChatHistoryTranscriptPort.class);
  private final TranscriptContentWatcher watcher = new TranscriptContentWatcher(transcripts);
  private final DefaultStyledDocument doc = new DefaultStyledDocument();
  private final AtomicInteger runs = new AtomicInteger();

  @Test
  void runsTheActionOnTheEdtStraightAwayWhenTheTranscriptAlreadyHasContent() throws Exception {
    insert("hello");
    when(transcripts.document(TARGET)).thenReturn(doc);
    AtomicBoolean ranOnEdt = new AtomicBoolean();

    watcher.whenTranscriptHasContent(
        TARGET,
        () -> {
          ranOnEdt.set(SwingUtilities.isEventDispatchThread());
          runs.incrementAndGet();
        });
    flushEdt();

    assertEquals(1, runs.get());
    assertTrue(ranOnEdt.get());
    assertEquals(0, doc.getDocumentListeners().length);
  }

  @Test
  void waitsForTheFirstLineThenRunsOnceAndStopsListening() throws Exception {
    when(transcripts.document(TARGET)).thenReturn(doc);

    watcher.whenTranscriptHasContent(TARGET, runs::incrementAndGet);
    flushEdt();
    assertEquals(0, runs.get());
    assertEquals(1, doc.getDocumentListeners().length);

    insert("first");
    flushEdt();
    assertEquals(1, runs.get());
    assertEquals(0, doc.getDocumentListeners().length);

    insert("second");
    flushEdt();
    assertEquals(1, runs.get());
  }

  @Test
  void aRepeatRequestWhileOneIsWaitingDoesNotAddASecondListener() throws Exception {
    when(transcripts.document(TARGET)).thenReturn(doc);

    watcher.whenTranscriptHasContent(TARGET, runs::incrementAndGet);
    watcher.whenTranscriptHasContent(TARGET, runs::incrementAndGet);
    flushEdt();
    assertEquals(1, doc.getDocumentListeners().length);

    insert("first");
    flushEdt();
    assertEquals(1, runs.get());
  }

  @Test
  void aCancelledWaitNeverRunsAndStopsListening() throws Exception {
    when(transcripts.document(TARGET)).thenReturn(doc);
    watcher.whenTranscriptHasContent(TARGET, runs::incrementAndGet);
    flushEdt();

    watcher.cancel(TARGET);
    assertEquals(0, doc.getDocumentListeners().length);

    insert("first");
    flushEdt();
    assertEquals(0, runs.get());
  }

  @Test
  void aTargetWithoutATranscriptIsLeftAlone() throws Exception {
    watcher.whenTranscriptHasContent(TARGET, runs::incrementAndGet);
    flushEdt();
    watcher.cancel(TARGET);

    assertEquals(0, runs.get());
    assertFalse(watcher.hasContent(TARGET));
  }

  @Test
  void reportsWhetherTheTranscriptShowsAnything() throws Exception {
    when(transcripts.document(TARGET)).thenReturn(doc);
    assertFalse(watcher.hasContent(TARGET));

    insert("hello");
    assertTrue(watcher.hasContent(TARGET));
  }

  private void insert(String text) throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          try {
            doc.insertString(doc.getLength(), text, null);
          } catch (Exception e) {
            throw new IllegalStateException(e);
          }
        });
  }

  /** Two passes: the listener defers its check to a later EDT turn. */
  private static void flushEdt() throws Exception {
    SwingUtilities.invokeAndWait(() -> {});
    SwingUtilities.invokeAndWait(() -> {});
  }
}

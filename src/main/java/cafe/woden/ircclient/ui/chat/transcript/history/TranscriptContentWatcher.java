package cafe.woden.ircclient.ui.chat.transcript.history;

import cafe.woden.ircclient.logging.history.ChatHistoryTranscriptPort;
import cafe.woden.ircclient.model.TargetRef;
import java.util.concurrent.ConcurrentHashMap;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.StyledDocument;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.jmolecules.architecture.layered.InterfaceLayer;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * Defers an action until a transcript has something in it.
 *
 * <p>Used so the paging control is not offered above an empty transcript. A waiting action holds
 * one listener on the transcript's document; it is removed when the action fires or the wait is
 * cancelled.
 */
@Component
@InterfaceLayer
@Lazy
@RequiredArgsConstructor
public class TranscriptContentWatcher {

  @NonNull private final ChatHistoryTranscriptPort transcripts;

  private final ConcurrentHashMap<TargetRef, DocumentListener> waiting = new ConcurrentHashMap<>();

  void whenTranscriptHasContent(TargetRef target, Runnable action) {
    SwingUtilities.invokeLater(
        () -> {
          StyledDocument doc = transcripts.document(target);
          if (doc == null) return;

          if (doc.getLength() > 0) {
            action.run();
            return;
          }

          waiting.computeIfAbsent(
              target,
              t -> {
                DocumentListener l =
                    new DocumentListener() {
                      @Override
                      public void insertUpdate(DocumentEvent e) {
                        fireOnceContentIsVisible();
                      }

                      @Override
                      public void removeUpdate(DocumentEvent e) {
                        // ignore
                      }

                      @Override
                      public void changedUpdate(DocumentEvent e) {
                        // ignore
                      }

                      private void fireOnceContentIsVisible() {
                        SwingUtilities.invokeLater(
                            () -> {
                              StyledDocument d = transcripts.document(target);
                              if (d == null || d.getLength() == 0) return;

                              action.run();

                              DocumentListener existing = waiting.remove(target);
                              if (existing != null) {
                                try {
                                  d.removeDocumentListener(existing);
                                } catch (Exception ignored) {
                                }
                              }
                            });
                      }
                    };
                try {
                  doc.addDocumentListener(l);
                } catch (Exception ignored) {
                }
                return l;
              });
        });
  }

  void cancel(TargetRef target) {
    DocumentListener l = waiting.remove(target);
    if (l == null) return;
    try {
      StyledDocument doc = transcripts.document(target);
      if (doc != null) doc.removeDocumentListener(l);
    } catch (Exception ignored) {
    }
  }

  boolean hasContent(TargetRef target) {
    StyledDocument doc = transcripts.document(target);
    return doc != null && doc.getLength() > 0;
  }
}

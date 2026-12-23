package cafe.woden.ircclient.ui.chat.transcript.history;

import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.Position;

/**
 * Remembers what the reader was looking at so the viewport can be put back after older history is
 * prepended above it. Best-effort: every failure leaves the viewport where Swing put it.
 */
final class HistoryScrollAnchor {
  private final JViewport viewport;
  private final Point beforePos;
  private final int beforeViewHeight;
  private final Position anchor;
  private final int intraLineDeltaY;

  private HistoryScrollAnchor(
      JViewport viewport,
      Point beforePos,
      int beforeViewHeight,
      Position anchor,
      int intraLineDeltaY) {
    this.viewport = viewport;
    this.beforePos = beforePos;
    this.beforeViewHeight = beforeViewHeight;
    this.anchor = anchor;
    this.intraLineDeltaY = intraLineDeltaY;
  }

  static HistoryScrollAnchor capture(Component control) {
    if (control == null) return null;
    try {
      JViewport vp = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, control);
      if (vp == null) return null;
      var view = vp.getView();
      if (view == null) return null;
      if (!(view instanceof javax.swing.text.JTextComponent text)) return null;
      Document doc = text.getDocument();
      if (doc == null) return null;

      Point p = vp.getViewPosition();
      if (p == null) p = new Point(0, 0);
      int viewHeight =
          view.getPreferredSize() != null ? view.getPreferredSize().height : view.getHeight();
      if (viewHeight < 0) viewHeight = 0;

      // Find the first visible model position for the top-left of the viewport.
      int anchorOffset = text.viewToModel2D(new Point(p));
      if (anchorOffset < 0) anchorOffset = 0;
      if (anchorOffset > doc.getLength()) anchorOffset = doc.getLength();

      Position pos;
      try {
        pos = doc.createPosition(anchorOffset);
      } catch (BadLocationException e) {
        return null;
      }

      // Preserve sub-line pixel offset so we don't "snap" to the top of a wrapped line.
      int rectY = 0;
      try {
        Rectangle r = text.modelToView2D(anchorOffset).getBounds();
        rectY = r != null ? r.y : 0;
      } catch (Exception ignored) {
        rectY = 0;
      }
      int deltaY = p.y - rectY;
      if (deltaY < 0) deltaY = 0;

      return new HistoryScrollAnchor(vp, new Point(p), viewHeight, pos, deltaY);
    } catch (Exception ignored) {
      return null;
    }
  }

  void restoreDuringInsertIfNeeded() {
    restoreIfNeeded(false);
  }

  void restoreAfterFinalInsertIfNeeded() {
    restoreIfNeeded(true);
  }

  private void restoreIfNeeded(boolean preciseAnchor) {
    try {
      if (viewport == null) return;
      var view = viewport.getView();
      if (view == null) return;
      if (!(view instanceof javax.swing.text.JTextComponent text)) return;

      int viewH =
          view.getPreferredSize() != null ? view.getPreferredSize().height : view.getHeight();
      if (viewH < 0) viewH = 0;
      int extentH = viewport.getExtentSize() != null ? viewport.getExtentSize().height : 0;
      int maxY = Math.max(0, viewH - extentH);

      if (beforePos == null) return;

      int currentViewHeight =
          view.getPreferredSize() != null ? view.getPreferredSize().height : view.getHeight();
      if (currentViewHeight < 0) currentViewHeight = 0;
      int prependedHeightDelta = Math.max(0, currentViewHeight - beforeViewHeight);

      int newY = beforePos.y + prependedHeightDelta;
      if (preciseAnchor && anchor != null) {
        int off = anchor.getOffset();
        if (off < 0) off = 0;
        Document doc = text.getDocument();
        if (doc != null && off > doc.getLength()) off = doc.getLength();
        try {
          Rectangle r = text.modelToView2D(off).getBounds();
          if (r != null) {
            int anchorY = r.y + intraLineDeltaY;
            // When pinned at top before prepend, model-position anchoring can track the control
            // row.
            // Keep at least the height-delta offset so the prior top message remains visible.
            newY = Math.max(anchorY, beforePos.y + prependedHeightDelta);
          }
        } catch (Exception ignored) {
        }
      }

      if (newY > maxY) newY = maxY;
      if (newY < 0) newY = 0;

      viewport.setViewPosition(new Point(beforePos.x, newY));
    } catch (Exception ignored) {
      // Best-effort: never break the UI.
    }
  }
}

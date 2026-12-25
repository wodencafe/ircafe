package cafe.woden.ircclient.ui.text;

import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.Objects;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.ActionMap;
import javax.swing.JComponent;
import javax.swing.JTextPane;
import javax.swing.KeyStroke;
import javax.swing.text.AbstractDocument;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultEditorKit;
import javax.swing.text.DocumentFilter;

/** Single-line styled text input that uses the emoji-aware editor kit. */
public final class SingleLineEmojiTextPane extends JTextPane {

  public SingleLineEmojiTextPane() {
    setEditorKit(EmojiEditorKits.singleLine());
    installEditorActionFallbacks();
    installSelectionCollapseBinding(KeyEvent.VK_LEFT, DefaultEditorKit.backwardAction, true);
    installSelectionCollapseBinding(KeyEvent.VK_RIGHT, DefaultEditorKit.forwardAction, false);
    if (getDocument() instanceof AbstractDocument doc) {
      doc.setDocumentFilter(new SingleLineDocumentFilter());
    }
  }

  private void installSelectionCollapseBinding(int key, String delegateName, boolean backward) {
    String actionName = "ircafe.collapseSelection." + delegateName;
    // Only plain arrows collapse a selection; modified arrows retain the LAF's navigation.
    getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key, 0), actionName);
    getActionMap()
        .put(
            actionName,
            new AbstractAction() {
              @Override
              public void actionPerformed(ActionEvent event) {
                int start = getSelectionStart();
                int end = getSelectionEnd();
                if (start != end) {
                  setCaretPosition(backward ? start : end);
                  return;
                }
                // Resolve at invocation time so theme changes and editor fallbacks still apply.
                Action delegate = getActionMap().get(delegateName);
                if (delegate != null && delegate.isEnabled()) {
                  delegate.actionPerformed(event);
                }
              }
            });
  }

  private void installEditorActionFallbacks() {
    ActionMap editorActions = new ActionMap();
    for (Action action : getEditorKit().getActions()) {
      editorActions.put(action.getValue(Action.NAME), action);
    }
    // DarkLAF's shared editor UI bridge can remove another pane's standard actions during a
    // component-tree refresh. Keep the editor kit's actions available locally, while allowing
    // application bindings and the current LAF's actions to take precedence.
    ActionMap actions =
        new ActionMap() {
          @Override
          public Action get(Object key) {
            Action action = super.get(key);
            return action != null ? action : editorActions.get(key);
          }
        };
    actions.setParent(getActionMap());
    setActionMap(actions);
  }

  @Override
  protected void paintComponent(Graphics g) {
    if (isOpaque()) {
      super.paintComponent(g);
      return;
    }
    // Synth/Nimbus UI.update paints its background even for a non-opaque text pane.
    // Paint the editor directly so the compose shell remains visible behind the text.
    if (getUI() != null) {
      Graphics copy = g.create();
      try {
        getUI().paint(copy, this);
      } finally {
        copy.dispose();
      }
    }
  }

  @Override
  public boolean getScrollableTracksViewportWidth() {
    return false;
  }

  @Override
  public Dimension getMinimumSize() {
    Dimension preferred = getPreferredSize();
    return new Dimension(0, preferred != null ? preferred.height : 0);
  }

  @Override
  public Dimension getPreferredSize() {
    Dimension preferred = super.getPreferredSize();
    java.awt.FontMetrics metrics = getFontMetrics(getFont());
    int minHeight = metrics.getHeight() + getInsets().top + getInsets().bottom;
    preferred.height = Math.max(preferred.height, minHeight);
    return preferred;
  }

  private static final class SingleLineDocumentFilter extends DocumentFilter {
    @Override
    public void insertString(FilterBypass fb, int offset, String string, AttributeSet attr)
        throws BadLocationException {
      String normalized = normalize(string);
      if (!normalized.isEmpty()) {
        super.insertString(fb, offset, normalized, attr);
      }
    }

    @Override
    public void replace(FilterBypass fb, int offset, int length, String text, AttributeSet attrs)
        throws BadLocationException {
      super.replace(fb, offset, length, normalize(text), attrs);
    }

    private static String normalize(String text) {
      String raw = Objects.toString(text, "");
      if (raw.isEmpty()) {
        return raw;
      }
      return raw.replace("\r\n", " ")
          .replace('\r', ' ')
          .replace('\n', ' ')
          .replace('\u2028', ' ')
          .replace('\u2029', ' ');
    }
  }
}

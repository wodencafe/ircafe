package cafe.woden.ircclient.ui.channellist;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.util.Objects;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

/** The questions that the channel details window asks before it changes anything. */
interface ChannelDetailsPrompts {

  /** Returns the trimmed answer, or an empty string if the user cancelled. */
  String ask(String message, String initialValue);

  boolean confirm(String message, String title);

  /** Asks with dialogs owned by the window that contains {@code parent}. */
  static ChannelDetailsPrompts dialogs(Component parent) {
    return new ChannelDetailsPrompts() {
      @Override
      public String ask(String message, String initialValue) {
        if (GraphicsEnvironment.isHeadless()) return "";
        String answer =
            JOptionPane.showInputDialog(
                SwingUtilities.getWindowAncestor(parent), message, initialValue);
        return Objects.toString(answer, "").trim();
      }

      @Override
      public boolean confirm(String message, String title) {
        if (GraphicsEnvironment.isHeadless()) return false;
        int choice =
            JOptionPane.showConfirmDialog(
                SwingUtilities.getWindowAncestor(parent),
                message,
                title,
                JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.WARNING_MESSAGE);
        return choice == JOptionPane.OK_OPTION;
      }
    };
  }
}

package cafe.woden.ircclient.ui.shell;

import cafe.woden.ircclient.diagnostics.api.RuntimeJfrPort;
import cafe.woden.ircclient.ui.localization.UiMessages;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.Toolkit;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

/** Shows heap use in detail, with garbage collection and Java Flight Recorder tools. */
final class MemoryDialog extends JDialog {

  private final Component parent;
  private final UiMessages messages;
  private final JfrReports jfr;
  private final AtomicBoolean jfrSnapshotInProgress = new AtomicBoolean(false);
  private final JProgressBar gauge;
  private final MemoryDialGauge dial;
  private final JLabel details;

  /**
   * @param parent shows a wait cursor during a JFR snapshot; its window owns this one
   * @param onGarbageCollected runs after the user asked for a garbage collection
   */
  MemoryDialog(
      Component parent, UiMessages messages, RuntimeJfrPort jfr, Runnable onGarbageCollected) {
    super(
        SwingUtilities.getWindowAncestor(parent) instanceof Frame frame ? frame : null,
        messages.text("app.menu.memory.dialog.title"),
        false);
    this.parent = parent;
    this.messages = messages;
    this.jfr = new JfrReports(messages, jfr);
    setDefaultCloseOperation(WindowConstants.HIDE_ON_CLOSE);

    gauge = new JProgressBar(0, 100);
    gauge.setStringPainted(true);
    gauge.setPreferredSize(new Dimension(240, 22));
    dial = new MemoryDialGauge(message("app.menu.memory.dialog.dial.tooltip"));
    details = new JLabel();

    JButton gcButton = new JButton(message("app.menu.memory.dialog.runGc"));
    gcButton.addActionListener(
        e -> {
          System.gc();
          onGarbageCollected.run();
        });
    JButton closeButton = new JButton(message("common.button.close"));
    closeButton.addActionListener(e -> setVisible(false));

    JButton jfrStatusButton = new JButton(message("app.menu.memory.dialog.jfrStatus"));
    jfrStatusButton.addActionListener(e -> showJfrStatusDialog());

    JButton jfrSnapshotButton = new JButton(message("app.menu.memory.dialog.jfrSnapshot"));
    jfrSnapshotButton.addActionListener(e -> showJfrSnapshotDialog());

    JPanel controls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    controls.add(jfrStatusButton);
    controls.add(jfrSnapshotButton);
    controls.add(gcButton);
    controls.add(closeButton);

    JPanel metrics = new JPanel(new BorderLayout(12, 0));
    metrics.setOpaque(false);
    metrics.add(dial, BorderLayout.WEST);
    metrics.add(details, BorderLayout.CENTER);

    JPanel content = new JPanel(new BorderLayout(10, 10));
    content.setBorder(javax.swing.BorderFactory.createEmptyBorder(12, 12, 12, 12));
    content.add(gauge, BorderLayout.NORTH);
    content.add(metrics, BorderLayout.CENTER);
    content.add(controls, BorderLayout.SOUTH);

    setContentPane(content);
    setSize(520, 280);
  }

  void showSnapshot(MemorySnapshot snapshot) {
    if (snapshot.hasMax()) {
      int percent = snapshot.percentUsed();
      gauge.setIndeterminate(false);
      gauge.setValue(percent);
      gauge.setString(message("app.menu.memory.dialog.gauge.used", percent));
    } else {
      gauge.setIndeterminate(true);
      gauge.setString(message("app.menu.memory.dialog.gauge.maxUnknown"));
    }
    dial.setSnapshot(snapshot);

    details.setText(
        "<html>"
            + message(
                "app.menu.memory.dialog.details.usedHeap",
                MemorySnapshot.toMib(snapshot.usedBytes()))
            + "<br>"
            + message(
                "app.menu.memory.dialog.details.committedHeap",
                MemorySnapshot.toMib(snapshot.committedBytes()))
            + "<br>"
            + message(
                "app.menu.memory.dialog.details.freeHeap",
                MemorySnapshot.toMib(snapshot.freeBytes()))
            + "<br>"
            + message(
                "app.menu.memory.dialog.details.maxHeap",
                snapshot.hasMax()
                    ? MemorySnapshot.toMib(snapshot.maxBytes())
                    : message("app.menu.memory.unknown"))
            + "<br>"
            + message("app.menu.memory.dialog.details.usage", snapshot.usageText())
            + "</html>");
  }

  private void showJfrStatusDialog() {
    showMultilineInfoDialog(message("app.menu.memory.dialog.jfrStatus"), jfr.status());
  }

  private void showJfrSnapshotDialog() {
    if (!jfrSnapshotInProgress.compareAndSet(false, true)) {
      Toolkit.getDefaultToolkit().beep();
      showMultilineInfoDialog(
          message("app.menu.memory.dialog.jfrSnapshot"),
          message("app.menu.memory.jfr.snapshot.busy"));
      return;
    }
    setJfrSnapshotBusy(true);
    jfr.captureSnapshotAsync(
        report ->
            SwingUtilities.invokeLater(
                () -> {
                  try {
                    showMultilineInfoDialog(message("app.menu.memory.dialog.jfrSnapshot"), report);
                  } finally {
                    setJfrSnapshotBusy(false);
                    jfrSnapshotInProgress.set(false);
                  }
                }));
  }

  private void showMultilineInfoDialog(String title, String body) {
    JTextArea text = new JTextArea(Objects.toString(body, ""));
    text.setEditable(false);
    text.setLineWrap(true);
    text.setWrapStyleWord(true);
    text.setCaretPosition(0);
    JScrollPane scroll = new JScrollPane(text);
    scroll.setPreferredSize(new Dimension(760, 420));
    JOptionPane.showMessageDialog(
        SwingUtilities.getWindowAncestor(parent), scroll, title, JOptionPane.INFORMATION_MESSAGE);
  }

  private void setJfrSnapshotBusy(boolean busy) {
    Cursor cursor =
        busy ? Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR) : Cursor.getDefaultCursor();
    parent.setCursor(cursor);
    setCursor(cursor);
  }

  private String message(String code, Object... args) {
    return messages.text(code, args);
  }
}

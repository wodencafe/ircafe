package cafe.woden.ircclient.ui.logviewer;

import cafe.woden.ircclient.logging.viewer.ChatLogViewerRow;
import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.util.MigConstraints;
import cafe.woden.ircclient.ui.util.MigLayouts;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Window;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/** Shows everything that was logged for one line. */
final class LogRowDetailsDialog {

  private static final UiMessages MESSAGES = UiMessages.bundledDefaults();

  private LogRowDetailsDialog() {}

  /** Shows the window and waits until the user closes it. */
  static void show(Component parent, ChatLogViewerRow row) {
    Window owner = SwingUtilities.getWindowAncestor(parent);
    String title =
        row.serverId().isEmpty()
            ? message("logViewer.details.title")
            : message("logViewer.details.title.server", row.serverId());
    JDialog dialog = new JDialog(owner, title, Dialog.ModalityType.APPLICATION_MODAL);
    dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);

    JButton close = new JButton(message("common.button.close"));
    close.addActionListener(e -> dialog.dispose());
    JPanel actions = new JPanel(MigLayouts.fillXGrowTrailing());
    actions.add(new JLabel(""), MigConstraints.growX());
    actions.add(close, MigConstraints.tagOk());

    JPanel content = new JPanel(MigLayouts.singleColumnFill(12, "[][grow,fill][]"));
    content.add(fields(row), MigConstraints.growX());
    content.add(messageText(row), MigConstraints.growPush());
    content.add(actions, MigConstraints.growX());

    dialog.setContentPane(content);
    dialog.getRootPane().setDefaultButton(close);
    dialog.pack();
    dialog.setSize(Math.max(760, dialog.getWidth()), Math.max(520, dialog.getHeight()));
    dialog.setLocationRelativeTo(owner == null ? parent : owner);
    dialog.setVisible(true);
  }

  private static JPanel fields(ChatLogViewerRow row) {
    JPanel form = new JPanel(MigLayouts.twoColumnForm(0));
    addField(form, "rowId", row.id() > 0L ? String.valueOf(row.id()) : "");
    addField(form, "time", LogColumn.TIME.valueOf(row));
    addField(form, "server", row.serverId());
    addField(form, "target", row.target());
    addField(form, "nick", row.fromNick());
    addField(form, "hostmask", row.hostmask());
    addField(form, "direction", row.direction().name());
    addField(form, "kind", row.kind().name());
    addField(form, "messageId", row.messageId());
    addField(form, "messageTags", LogColumn.TAGS.valueOf(row));
    addField(form, "meta", row.metaJson());
    return form;
  }

  private static void addField(JPanel form, String name, String value) {
    form.add(new JLabel(message("logViewer.details.field." + name)));
    JTextField field = new JTextField(value);
    field.setEditable(false);
    field.setCaretPosition(0);
    form.add(field, MigConstraints.growX());
  }

  private static JPanel messageText(ChatLogViewerRow row) {
    JTextArea text = new JTextArea(row.text());
    text.setEditable(false);
    text.setLineWrap(true);
    text.setWrapStyleWord(true);
    text.setCaretPosition(0);

    JPanel panel = new JPanel(MigLayouts.singleColumnFill(0, "[]4[grow,fill]"));
    panel.add(new JLabel(message("logViewer.details.message")), MigConstraints.growX());
    panel.add(new JScrollPane(text), MigConstraints.growPushMinHeight(140));
    return panel;
  }

  private static String message(String code, Object... args) {
    return MESSAGES.text(code, args);
  }
}

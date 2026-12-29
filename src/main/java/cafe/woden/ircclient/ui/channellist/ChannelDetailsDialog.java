package cafe.woden.ircclient.ui.channellist;

import static cafe.woden.ircclient.ui.channellist.ChannelListKeys.normalizeChannel;
import static cafe.woden.ircclient.ui.channellist.ChannelListKeys.normalizeServerId;
import static cafe.woden.ircclient.ui.channellist.ChannelListWidgets.readOnlyArea;
import static cafe.woden.ircclient.ui.channellist.ChannelListWidgets.setAreaText;
import static cafe.woden.ircclient.ui.channellist.ChannelListWidgets.setFieldText;

import cafe.woden.ircclient.ui.channellist.ChannelListPanel.ManagedChannelRow;
import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.util.MigConstraints;
import cafe.woden.ircclient.ui.util.MigLayoutConstraints;
import cafe.woden.ircclient.ui.util.MigLayouts;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Objects;
import java.util.OptionalInt;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/** The window that shows one channel's details, kept up to date while it is open. */
final class ChannelDetailsDialog {

  enum Source {
    MANAGED,
    SERVER_LIST
  }

  record Details(
      String serverId,
      Source source,
      String channel,
      String state,
      String topic,
      String modes,
      String modeSummary,
      int users,
      int notifications,
      boolean autoReattach) {}

  /** Where the open window reads the latest facts about its channel. */
  interface Lookup {

    /** Returns the managed channel, or {@code null} if it is not managed. */
    ManagedChannelRow managedChannel(String serverId, String channel);

    /** Returns the user count from the server's channel list, if the channel was listed. */
    OptionalInt listedUsers(String serverId, String channel);

    /** Returns the channel's topic, or an empty string if it is not known. */
    String topic(String serverId, String channel);
  }

  private record OpenWindow(
      JDialog dialog,
      String serverId,
      String channel,
      Source source,
      JTextField stateField,
      JTextField usersField,
      JTextField notificationsField,
      JTextField modesField,
      JTextArea modeSummaryArea,
      JButton setModesButton,
      JTextField autoReattachField,
      JTextArea topicArea,
      ChannelBanListPanel banListPanel) {}

  private final Component parent;
  private final UiMessages messages;
  private final ChannelModeSnapshots modes;
  private final ChannelRequests requests;
  private final Lookup lookup;
  private final ChannelDetailsPrompts prompts;
  private OpenWindow open;

  ChannelDetailsDialog(
      Component parent,
      UiMessages messages,
      ChannelModeSnapshots modes,
      ChannelRequests requests,
      Lookup lookup) {
    this.parent = Objects.requireNonNull(parent, "parent");
    this.messages = Objects.requireNonNull(messages, "messages");
    this.modes = Objects.requireNonNull(modes, "modes");
    this.requests = Objects.requireNonNull(requests, "requests");
    this.lookup = Objects.requireNonNull(lookup, "lookup");
    this.prompts = ChannelDetailsPrompts.dialogs(parent);
  }

  /** Opens the window, replacing one that is already open, and waits until it is closed. */
  void show(Details details) {
    OpenWindow existing = open;
    if (existing != null && existing.dialog().isDisplayable()) {
      existing.dialog().dispose();
    }

    String sid = normalizeServerId(details.serverId());
    String channel = normalizeChannel(details.channel());

    JTextField stateField = readOnlyField(details.state());
    JTextField usersField =
        readOnlyField(
            details.users() < 0
                ? message("channelList.details.value.unavailableWhileDisconnected")
                : String.valueOf(details.users()));
    JTextField notificationsField =
        readOnlyField(String.valueOf(Math.max(0, details.notifications())));
    JTextField modesField =
        readOnlyField(fallback(details.modes(), message("channelList.value.unknown")));
    JTextField autoReattachField =
        readOnlyField(
            details.autoReattach()
                ? message("channelList.details.value.enabled")
                : message("channelList.details.value.disabled"));
    JTextArea modeSummaryArea =
        readOnlyArea(fallback(details.modeSummary(), modes.describe(sid, details.modes())), 4);
    JTextArea topicArea =
        readOnlyArea(fallback(details.topic(), message("channelList.details.value.none")), 4);
    ChannelBanListPanel banListPanel =
        new ChannelBanListPanel(messages, requests, prompts, sid, channel);

    JScrollPane modeSummaryScroll = new JScrollPane(modeSummaryArea);
    JScrollPane topicScroll = new JScrollPane(topicArea);
    modeSummaryScroll.setMinimumSize(new Dimension(180, 110));
    topicScroll.setMinimumSize(new Dimension(180, 120));

    JButton refreshModesButton = new JButton(message("channelList.details.button.refreshModes"));
    refreshModesButton.setFocusable(false);
    refreshModesButton.addActionListener(
        e -> {
          requests.refreshModes(sid, channel);
          setAreaText(
              modeSummaryArea, message("channelList.details.status.requestedMode", channel));
        });

    JButton setModesButton = new JButton(message("channelList.details.button.setModes"));
    setModesButton.setFocusable(false);
    setModesButton.addActionListener(
        e -> {
          String existingModes = Objects.toString(modesField.getText(), "").trim();
          String initial =
              message("channelList.value.unknown").equalsIgnoreCase(existingModes)
                  ? ""
                  : existingModes;
          String modeSpec = prompts.ask(message("channelList.details.prompt.setModes"), initial);
          if (modeSpec.isEmpty()) return;
          requests.setModes(sid, channel, modeSpec);
          setAreaText(
              modeSummaryArea, message("channelList.details.status.sentMode", channel, modeSpec));
        });

    boolean canEditModes = requests.canEditModes(sid, channel);
    setModesButton.setEnabled(canEditModes);
    setModesButton.setToolTipText(
        canEditModes
            ? message("channelList.details.button.setModes.tooltip.enabled")
            : message("channelList.details.editRequiresPrivileges"));

    JPanel detailsTab =
        new JPanel(
            MigLayouts.fillWrap(
                12,
                6,
                "[right][grow,fill][right][grow,fill][right][grow,fill]",
                "[]8[]8[]8[]8[grow,fill]"));
    detailsTab.add(new JLabel(message("channelList.details.field.server")));
    detailsTab.add(readOnlyField(details.serverId()), MigConstraints.growX());
    detailsTab.add(new JLabel(message("channelList.details.field.channel")));
    detailsTab.add(readOnlyField(details.channel()), MigConstraints.spanXGrowX(3));

    detailsTab.add(new JLabel(message("channelList.details.field.source")));
    detailsTab.add(
        readOnlyField(
            details.source() == Source.MANAGED
                ? message("channelList.details.source.managed")
                : message("channelList.details.source.serverList")),
        MigConstraints.growX());
    detailsTab.add(new JLabel(message("channelList.details.field.state")));
    detailsTab.add(stateField, MigConstraints.growX());
    detailsTab.add(new JLabel(message("channelList.details.field.autoJoin")));
    detailsTab.add(autoReattachField, MigConstraints.growX());

    detailsTab.add(new JLabel(message("channelList.details.field.users")));
    detailsTab.add(usersField, MigConstraints.growX());
    detailsTab.add(new JLabel(message("channelList.details.field.notifications")));
    detailsTab.add(notificationsField, MigConstraints.growX());
    detailsTab.add(new JLabel(message("channelList.details.field.modes")));
    detailsTab.add(modesField, MigConstraints.growX());

    JPanel modeSummaryPanel = new JPanel(new BorderLayout(0, 6));
    modeSummaryPanel.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
    JPanel modeActions = new JPanel(MigLayouts.fillX("[][]push", "[]"));
    modeActions.add(refreshModesButton);
    modeActions.add(setModesButton);
    modeSummaryPanel.add(modeActions, BorderLayout.NORTH);
    modeSummaryPanel.add(modeSummaryScroll, BorderLayout.CENTER);

    JPanel topicPanel = new JPanel(new BorderLayout());
    topicPanel.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
    topicPanel.add(topicScroll, BorderLayout.CENTER);

    detailsTab.add(
        new JLabel(message("channelList.details.field.modeSummary")), MigConstraints.alignYTop());
    detailsTab.add(modeSummaryPanel, MigConstraints.spanXGrowXMinHeight(5, 140));

    detailsTab.add(
        new JLabel(message("channelList.details.field.topic")), MigConstraints.alignYTop());
    detailsTab.add(topicPanel, MigConstraints.spanXGrowPushYMinHeight(5, 160));

    JTabbedPane detailsTabs = new JTabbedPane();
    detailsTabs.addTab(message("channelList.details.tab.details"), detailsTab);
    detailsTabs.addTab(message("channelList.details.tab.banList"), banListPanel);
    detailsTabs.setSelectedIndex(0);

    JButton closeButton = new JButton(message("common.button.close"));
    JPanel south = new JPanel(MigLayouts.fillX("0 12 12 12", "[grow, right]", "[]"));
    south.add(closeButton);

    JPanel root =
        new JPanel(
            MigLayouts.fillWrap(
                0, 1, MigLayoutConstraints.GROW_FILL, MigLayoutConstraints.GROW_FILL_TRAILING));
    root.add(detailsTabs, MigConstraints.growPush());
    root.add(south, MigConstraints.growX());

    Window owner = SwingUtilities.getWindowAncestor(parent);
    JDialog dialog =
        new JDialog(
            owner,
            message("channelList.details.dialog.title", details.channel()),
            Dialog.ModalityType.APPLICATION_MODAL);
    dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
    dialog.setContentPane(root);
    dialog.setSize(700, 520);
    dialog.setMinimumSize(new Dimension(620, 420));
    dialog.setLocationRelativeTo(owner);
    dialog.getRootPane().setDefaultButton(closeButton);
    closeButton.addActionListener(e -> dialog.dispose());

    open =
        new OpenWindow(
            dialog,
            sid,
            channel,
            details.source(),
            stateField,
            usersField,
            notificationsField,
            modesField,
            modeSummaryArea,
            setModesButton,
            autoReattachField,
            topicArea,
            banListPanel);
    dialog.addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowClosed(WindowEvent e) {
            if (open != null && open.dialog() == dialog) open = null;
          }
        });
    refresh();
    dialog.setVisible(true);
  }

  /** Refreshes the open window if it is showing the given channel. */
  void refresh(String serverId, String channel) {
    OpenWindow state = open;
    if (state == null) return;
    String sid = normalizeServerId(serverId);
    String ch = normalizeChannel(channel);
    if (sid.isEmpty() || ch.isEmpty()) return;
    if (!sid.equals(state.serverId())) return;
    if (!ch.equalsIgnoreCase(state.channel())) return;
    refresh();
  }

  /** Shows the latest data in the open window, if there is one. */
  void refresh() {
    if (!SwingUtilities.isEventDispatchThread()) {
      SwingUtilities.invokeLater(this::refresh);
      return;
    }

    OpenWindow state = open;
    if (state == null) return;
    if (!state.dialog().isDisplayable()) {
      // Newly-created modal dialogs are not displayable until setVisible(true) enters the nested
      // event loop. Keep the state so asynchronous updates can still land in the open dialog.
      return;
    }

    String sid = state.serverId();
    String channel = state.channel();
    ManagedChannelRow managed = lookup.managedChannel(sid, channel);
    OptionalInt listedUsers = lookup.listedUsers(sid, channel);

    String statusText =
        managed == null
            ? message("channelList.state.notManaged")
            : (managed.detached()
                ? message("channelList.state.disconnected")
                : message("channelList.state.connected"));
    String modesText = modes.rawModesOrUnknown(sid, channel);
    String modeSummaryText = modes.summary(sid, channel, modesText);
    String notificationsText =
        managed == null ? "0" : String.valueOf(Math.max(0, managed.notifications()));
    String autoReattachText =
        managed == null
            ? message("channelList.state.notManaged")
            : (managed.autoReattach()
                ? message("channelList.details.value.enabled")
                : message("channelList.details.value.disabled"));
    String usersText;
    if (state.source() == Source.MANAGED) {
      if (managed == null) {
        usersText = message("channelList.details.value.notAvailable");
      } else {
        usersText =
            managed.detached()
                ? message("channelList.details.value.unavailableWhileDisconnected")
                : String.valueOf(managed.users());
      }
    } else if (listedUsers.isPresent()) {
      usersText = String.valueOf(listedUsers.getAsInt());
    } else if (managed != null && !managed.detached()) {
      usersText = String.valueOf(managed.users());
    } else {
      usersText = message("channelList.details.value.notAvailable");
    }
    String topicText = lookup.topic(sid, channel);

    setFieldText(state.stateField(), statusText);
    setFieldText(state.usersField(), usersText);
    setFieldText(state.notificationsField(), notificationsText);
    setFieldText(state.modesField(), modesText);
    setAreaText(state.modeSummaryArea(), modeSummaryText);
    setFieldText(state.autoReattachField(), autoReattachText);
    setAreaText(state.topicArea(), fallback(topicText, message("channelList.details.value.none")));
    boolean canEditModes = requests.canEditModes(sid, channel);
    state.setModesButton().setEnabled(canEditModes);
    state
        .setModesButton()
        .setToolTipText(
            canEditModes
                ? message("channelList.details.button.setModes.tooltip.enabled")
                : message("channelList.details.editRequiresPrivileges"));
    state.banListPanel().refresh();
  }

  private JTextField readOnlyField(String value) {
    JTextField field = new JTextField(fallback(value, message("channelList.value.unknown")));
    field.setEditable(false);
    field.setCaretPosition(0);
    return field;
  }

  private String message(String code, Object... args) {
    return messages.text(code, args);
  }

  private static String fallback(String value, String fallback) {
    String v = Objects.toString(value, "").trim();
    return v.isEmpty() ? Objects.toString(fallback, "") : v;
  }
}

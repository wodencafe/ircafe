package cafe.woden.ircclient.ui.channellist;

import static cafe.woden.ircclient.ui.channellist.ChannelListKeys.normalizeChannel;
import static cafe.woden.ircclient.ui.channellist.ChannelListKeys.normalizeServerId;

import cafe.woden.ircclient.state.api.ModeVocabulary;
import cafe.woden.ircclient.ui.backend.BackendUiContext;
import cafe.woden.ircclient.ui.backend.BackendUiProfile;
import cafe.woden.ircclient.ui.localization.UiMessages;
import java.awt.BorderLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.function.BiPredicate;
import java.util.function.Function;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;

/** Swing panel for server /LIST results and managed channel state/actions. */
public final class ChannelListPanel extends JPanel {

  public enum ManagedSortMode {
    ALPHABETICAL,
    MOST_RECENT_ACTIVITY,
    MOST_UNREAD_MESSAGES,
    MOST_UNREAD_NOTIFICATIONS,
    CUSTOM
  }

  public record ManagedChannelRow(
      String channel, boolean detached, boolean autoReattach, int users, int notifications) {

    public ManagedChannelRow(String channel, boolean detached, boolean autoReattach) {
      this(channel, detached, autoReattach, 0, 0);
    }

    public ManagedChannelRow {
      channel = Objects.toString(channel, "").trim();
      users = Math.max(0, users);
      notifications = Math.max(0, notifications);
    }
  }

  public record BanListEntryRow(String mask, String setBy, String setAt) {
    public BanListEntryRow {
      mask = Objects.toString(mask, "").trim();
      setBy = Objects.toString(setBy, "").trim();
      setAt = Objects.toString(setAt, "").trim();
    }
  }

  public record BanListSnapshot(List<BanListEntryRow> entries, String summary) {
    public static BanListSnapshot empty() {
      return new BanListSnapshot(List.of(), "");
    }

    public BanListSnapshot {
      ArrayList<BanListEntryRow> normalizedEntries = new ArrayList<>();
      if (entries != null) {
        for (BanListEntryRow entry : entries) {
          if (entry != null) normalizedEntries.add(entry);
        }
      }
      entries = List.copyOf(normalizedEntries);
      summary = Objects.toString(summary, "").trim();
    }

    public boolean hasEntries() {
      return !entries.isEmpty();
    }

    public boolean hasSummary() {
      return !summary.isEmpty();
    }
  }

  public record ListEntryRow(String channel, int visibleUsers, String topic) {}

  enum AlisRegistrationFilter {
    ANY,
    REGISTERED_ONLY,
    UNREGISTERED_ONLY
  }

  record AlisSearchOptions(
      boolean includeTopic,
      Integer minUsers,
      Integer maxUsers,
      Integer skipCount,
      boolean showModes,
      boolean showTopicSetter,
      AlisRegistrationFilter registrationFilter) {

    static AlisSearchOptions defaults(boolean includeTopic) {
      return new AlisSearchOptions(
          includeTopic, null, null, null, false, false, AlisRegistrationFilter.ANY);
    }
  }

  record MatrixListOptions(String searchTerm, String sinceToken, Integer limit) {
    static MatrixListOptions defaults() {
      return new MatrixListOptions("", "", MATRIX_LIST_DEFAULT_LIMIT);
    }

    MatrixListOptions {
      searchTerm = normalizeMatrixToken(searchTerm);
      sinceToken = normalizeMatrixToken(sinceToken);
      if (limit == null) {
        limit = Integer.valueOf(MATRIX_LIST_DEFAULT_LIMIT);
      } else {
        limit = Integer.valueOf(normalizeMatrixListLimit(limit.intValue()));
      }
    }
  }

  private static final int MATRIX_LIST_DEFAULT_LIMIT = 100;
  private static final int MATRIX_LIST_MAX_LIMIT = 200;

  private final UiMessages messages = UiMessages.bundledDefaults();
  private final ChannelModeSnapshots modeSnapshots =
      new ChannelModeSnapshots(new ChannelModeSummaryFormatter(messages));

  private volatile String serverId = "";
  private volatile ChannelListActions actions;
  private volatile BackendUiProfile backendUiProfile = BackendUiProfile.ircOnly("");
  private volatile BiPredicate<String, String> canEditChannelModes = (server, channel) -> false;
  private final ChannelRequests channelRequests =
      new ChannelRequests(
          () -> actions, (server, channel) -> canEditChannelModes.test(server, channel));
  private final ChannelDetailsDialog channelDetailsDialog =
      new ChannelDetailsDialog(
          this, messages, modeSnapshots, channelRequests, new ChannelDetailsLookup());

  private final ManagedChannelsPanel managedChannels =
      new ManagedChannelsPanel(
          messages, modeSnapshots, () -> actions, this::showManagedChannelDetails);

  private final ServerChannelListPanel serverList =
      new ServerChannelListPanel(
          messages,
          () -> actions,
          this::isMatrixServer,
          managedChannels::find,
          this::showListedChannelDetails,
          channelDetailsDialog::refresh);

  public ChannelListPanel() {
    super(new BorderLayout());

    JTabbedPane tabs = new JTabbedPane();
    tabs.addTab(message("channelList.tab.managedChannels"), managedChannels);
    tabs.addTab(message("channelList.tab.serverList"), serverList);
    tabs.setSelectedIndex(0);
    add(tabs, BorderLayout.CENTER);
  }

  public void setServerId(String serverId) {
    this.serverId = normalizeServerId(serverId);
    this.backendUiProfile = currentBackendUiProfile().withServerId(this.serverId);
    refreshCurrentServerViews();
    channelDetailsDialog.refresh();
  }

  public String currentServerId() {
    return serverId;
  }

  /** Connects the panel to its owner; until then its actions do nothing. */
  public void setActions(ChannelListActions actions) {
    this.actions = actions;
  }

  public void setBackendUiProfile(BackendUiProfile backendUiProfile) {
    BackendUiProfile profile =
        backendUiProfile == null ? BackendUiProfile.ircOnly("") : backendUiProfile;
    this.backendUiProfile = profile;
    this.serverId = profile.serverId();
    refreshCurrentServerViews();
    channelDetailsDialog.refresh();
    serverList.updateButtons();
  }

  public void setCanEditChannelModes(BiPredicate<String, String> canEditChannelModes) {
    this.canEditChannelModes =
        (canEditChannelModes == null) ? (server, channel) -> false : canEditChannelModes;
  }

  public void setModeVocabularyProvider(Function<String, ModeVocabulary> modeVocabularyProvider) {
    modeSnapshots.setVocabularyProvider(modeVocabularyProvider);
    channelDetailsDialog.refresh();
  }

  public void setChannelModeSnapshot(
      String serverId, String channel, String rawModes, String friendlySummary) {
    String sid = normalizeServerId(serverId);
    String ch = normalizeChannel(channel);
    if (sid.isEmpty() || ch.isEmpty()) return;

    modeSnapshots.put(sid, ch, rawModes, friendlySummary);

    managedChannels.refreshModes(sid);
    channelDetailsDialog.refresh(sid, ch);
  }

  public void showChannelDetails(String serverId, String channel) {
    if (!SwingUtilities.isEventDispatchThread()) {
      SwingUtilities.invokeLater(() -> showChannelDetails(serverId, channel));
      return;
    }

    String sid = normalizeServerId(serverId);
    String ch = normalizeChannel(channel);
    if (sid.isEmpty() || ch.isEmpty()) return;

    ChannelDetailsDialog.Details details = channelDetailsFor(sid, ch);
    if (details == null) return;
    channelDetailsDialog.show(details);
  }

  private ChannelDetailsDialog.Details channelDetailsFor(String serverId, String channel) {
    String sid = normalizeServerId(serverId);
    String ch = normalizeChannel(channel);
    if (sid.isEmpty() || ch.isEmpty()) return null;

    ManagedChannelRow managed = managedChannels.find(sid, ch);
    ListEntryRow list = serverList.find(sid, ch);

    String state =
        managed == null
            ? message("channelList.state.notManaged")
            : (managed.detached()
                ? message("channelList.state.disconnected")
                : message("channelList.state.connected"));
    String modes = modeSnapshots.rawModesOrUnknown(sid, ch);
    String modeSummary = modeSnapshots.summary(sid, ch, modes);
    String topic = topicFor(sid, ch);
    int users =
        managed != null
            ? (managed.detached() ? -1 : managed.users())
            : (list == null ? 0 : Math.max(0, list.visibleUsers()));
    int notifications = managed == null ? 0 : Math.max(0, managed.notifications());
    boolean autoReattach = managed != null && managed.autoReattach();
    ChannelDetailsDialog.Source source =
        managed != null
            ? ChannelDetailsDialog.Source.MANAGED
            : ChannelDetailsDialog.Source.SERVER_LIST;

    return new ChannelDetailsDialog.Details(
        sid, source, ch, state, topic, modes, modeSummary, users, notifications, autoReattach);
  }

  public void beginList(String serverId, String banner) {
    serverList.beginList(serverId, banner);
  }

  public void appendEntry(String serverId, String channel, int visibleUsers, String topic) {
    appendEntries(serverId, List.of(new ListEntryRow(channel, visibleUsers, topic)));
  }

  public void appendEntries(String serverId, List<ListEntryRow> entries) {
    serverList.appendEntries(serverId, entries);
  }

  public void endList(String serverId, String summary) {
    serverList.endList(serverId, summary);
  }

  public void setManagedChannels(
      String serverId, List<ManagedChannelRow> rows, ManagedSortMode mode) {
    String sid = normalizeServerId(serverId);
    if (sid.isEmpty()) return;

    managedChannels.setChannels(sid, rows, mode);
    channelDetailsDialog.refresh();
  }

  private void refreshCurrentServerViews() {
    serverList.showServer(serverId);
    managedChannels.showServer(serverId);
  }

  static String buildAlisCommand(String query, boolean includeTopic) {
    return buildAlisCommand(query, AlisSearchOptions.defaults(includeTopic));
  }

  static String buildAlisCommand(String query, AlisSearchOptions options) {
    return IrcChannelListUxMode.buildAlisCommand(query, options);
  }

  static String buildMatrixListCommand(MatrixListOptions options) {
    return MatrixChannelListUxMode.buildMatrixListCommand(options);
  }

  private boolean isMatrixServer(String sid) {
    String serverId = normalizeServerId(sid);
    if (serverId.isEmpty()) return false;
    BackendUiContext context = currentBackendUiProfile().backendUiContext();
    if (context == null) return false;
    try {
      return context.isMatrixServer(serverId);
    } catch (Exception ignored) {
      return false;
    }
  }

  private BackendUiProfile currentBackendUiProfile() {
    BackendUiProfile profile = backendUiProfile;
    return profile == null ? BackendUiProfile.ircOnly(serverId) : profile;
  }

  private void showManagedChannelDetails(String sid, ManagedChannelRow selected) {
    String topic = topicFor(sid, selected.channel());
    String modes = modeSnapshots.rawModesOrUnknown(sid, selected.channel());
    String modeSummary = modeSnapshots.summary(sid, selected.channel(), modes);

    ChannelDetailsDialog.Details details =
        new ChannelDetailsDialog.Details(
            sid,
            ChannelDetailsDialog.Source.MANAGED,
            selected.channel(),
            selected.detached()
                ? message("channelList.state.disconnected")
                : message("channelList.state.connected"),
            topic,
            modes,
            modeSummary,
            selected.detached() ? -1 : selected.users(),
            selected.notifications(),
            selected.autoReattach());
    channelDetailsDialog.show(details);
  }

  private void showListedChannelDetails(String sid, ListEntryRow selected) {
    ManagedChannelRow managed = managedChannels.find(sid, selected.channel());
    String state =
        managed == null
            ? message("channelList.state.notManaged")
            : (managed.detached()
                ? message("channelList.state.disconnected")
                : message("channelList.state.connected"));
    String modes = modeSnapshots.rawModesOrUnknown(sid, selected.channel());
    String modeSummary = modeSnapshots.summary(sid, selected.channel(), modes);
    int notifications = managed == null ? 0 : managed.notifications();
    boolean autoReattach = managed != null && managed.autoReattach();

    ChannelDetailsDialog.Details details =
        new ChannelDetailsDialog.Details(
            sid,
            ChannelDetailsDialog.Source.SERVER_LIST,
            selected.channel(),
            state,
            topicFor(sid, selected.channel()),
            modes,
            modeSummary,
            selected.visibleUsers(),
            notifications,
            autoReattach);
    channelDetailsDialog.show(details);
  }

  private String topicFor(String sid, String channel) {
    String reported = channelRequests.topic(sid, channel);
    if (!reported.isEmpty()) return reported;
    ListEntryRow row = serverList.find(sid, channel);
    return row == null ? "" : Objects.toString(row.topic(), "").trim();
  }

  private String message(String code, Object... args) {
    return messages.text(code, args);
  }

  public void refreshOpenChannelDetails(String serverId, String channel) {
    channelDetailsDialog.refresh(serverId, channel);
  }

  private static int normalizeMatrixListLimit(int limit) {
    int requested = limit <= 0 ? MATRIX_LIST_DEFAULT_LIMIT : limit;
    return Math.max(1, Math.min(requested, MATRIX_LIST_MAX_LIMIT));
  }

  private static String normalizeMatrixToken(String value) {
    return Objects.toString(value, "").trim();
  }

  private final class ChannelDetailsLookup implements ChannelDetailsDialog.Lookup {
    @Override
    public ManagedChannelRow managedChannel(String serverId, String channel) {
      return managedChannels.find(serverId, channel);
    }

    @Override
    public OptionalInt listedUsers(String serverId, String channel) {
      ListEntryRow row = serverList.find(serverId, channel);
      return row == null ? OptionalInt.empty() : OptionalInt.of(Math.max(0, row.visibleUsers()));
    }

    @Override
    public String topic(String serverId, String channel) {
      return topicFor(serverId, channel);
    }
  }
}

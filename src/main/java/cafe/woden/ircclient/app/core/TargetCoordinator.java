package cafe.woden.ircclient.app.core;

import cafe.woden.ircclient.app.api.ActiveTargetPort;
import cafe.woden.ircclient.app.api.PrivateMessageRequest;
import cafe.woden.ircclient.app.api.TargetChatHistoryPort;
import cafe.woden.ircclient.app.api.TargetLogMaintenancePort;
import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.app.outbound.backend.OutboundBackendCapabilityPolicy;
import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.config.api.IrcSessionRuntimeConfigPort;
import cafe.woden.ircclient.config.api.ServerRegistryPort;
import cafe.woden.ircclient.config.api.ServerTreeChannelStateConfigPort;
import cafe.woden.ircclient.config.execution.ExecutorConfig;
import cafe.woden.ircclient.ignore.api.IgnoreListQueryPort;
import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.irc.enrichment.UserInfoEnrichmentService;
import cafe.woden.ircclient.irc.playback.IrcBouncerPlaybackPort;
import cafe.woden.ircclient.irc.port.IrcTargetMembershipPort;
import cafe.woden.ircclient.irc.roster.UserListPort;
import cafe.woden.ircclient.irc.roster.UserhostQueryService;
import cafe.woden.ircclient.model.TargetRef;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import jakarta.annotation.PreDestroy;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.NonNull;
import org.jmolecules.architecture.hexagonal.Application;
import org.jmolecules.architecture.layered.ApplicationLayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

@Component
@Lazy
@Application
@ApplicationLayer
public class TargetCoordinator implements ActiveTargetPort {
  private static final Logger log = LoggerFactory.getLogger(TargetCoordinator.class);

  @NonNull private final UiPort ui;
  @NonNull private final UserListPort userListStore;

  @NonNull
  @Qualifier("ircTargetMembershipPort")
  private final IrcTargetMembershipPort targetMembership;

  @NonNull
  @Qualifier("ircClientService")
  private final IrcBouncerPlaybackPort bouncerPlayback;

  @NonNull private final ServerRegistryPort serverRegistry;
  @NonNull private final IrcSessionRuntimeConfigPort runtimeConfig;
  @NonNull private final ServerTreeChannelStateConfigPort channelStateConfig;
  @NonNull private final ConnectionCoordinator connectionCoordinator;
  @NonNull private final IgnoreListQueryPort ignoreList;
  private final OutboundBackendCapabilityPolicy backendCapabilityPolicy;
  @NonNull private final UserhostQueryService userhostQueryService;
  @NonNull private final UserInfoEnrichmentService userInfoEnrichmentService;
  @NonNull private final TargetChatHistoryPort targetChatHistoryPort;
  @NonNull private final TargetLogMaintenancePort targetLogMaintenancePort;

  @NonNull
  @Qualifier(ExecutorConfig.TARGET_COORDINATOR_MAINTENANCE_EXECUTOR)
  private final ExecutorService maintenanceExec;

  /**
   * UI refreshes for user-list metadata (away/account/hostmask/real-name) can arrive in huge bursts
   * (e.g., WHOX scans on big channels). Coalesce these to avoid rebuilding nick completions on the
   * EDT thousands of times.
   */
  @NonNull
  @Qualifier(ExecutorConfig.TARGET_COORDINATOR_USERS_REFRESH_SCHEDULER)
  private final ScheduledExecutorService usersRefreshExec;

  private final AtomicBoolean usersRefreshScheduled = new AtomicBoolean(false);

  private final CompositeDisposable disposables = new CompositeDisposable();
  private final Set<TargetRef> closedPrivateTargetsByUser = ConcurrentHashMap.newKeySet();
  private final Set<TargetRef> detachedChannelsByUserOrKick = ConcurrentHashMap.newKeySet();
  private final Set<TargetRef> locallyDetachedChannelsByUser = ConcurrentHashMap.newKeySet();
  private final Set<TargetRef> bouncerDetachedChannels = ConcurrentHashMap.newKeySet();
  private final Set<TargetRef> channelsClosedByUser = ConcurrentHashMap.newKeySet();

  private volatile TargetRef activeTarget;

  public TargetCoordinator(
      UiPort ui,
      UserListPort userListStore,
      IrcTargetMembershipPort targetMembership,
      IrcBouncerPlaybackPort bouncerPlayback,
      ServerRegistryPort serverRegistry,
      IrcSessionRuntimeConfigPort runtimeConfig,
      ConnectionCoordinator connectionCoordinator,
      IgnoreListQueryPort ignoreList,
      UserhostQueryService userhostQueryService,
      UserInfoEnrichmentService userInfoEnrichmentService,
      TargetChatHistoryPort targetChatHistoryPort,
      TargetLogMaintenancePort targetLogMaintenancePort,
      ExecutorService maintenanceExec,
      ScheduledExecutorService usersRefreshExec) {
    this(
        ui,
        userListStore,
        targetMembership,
        bouncerPlayback,
        serverRegistry,
        runtimeConfig,
        null,
        connectionCoordinator,
        ignoreList,
        userhostQueryService,
        userInfoEnrichmentService,
        targetChatHistoryPort,
        targetLogMaintenancePort,
        maintenanceExec,
        usersRefreshExec,
        null);
  }

  @Autowired
  public TargetCoordinator(
      UiPort ui,
      UserListPort userListStore,
      @Qualifier("ircTargetMembershipPort") IrcTargetMembershipPort targetMembership,
      @Qualifier("ircClientService") IrcBouncerPlaybackPort bouncerPlayback,
      ServerRegistryPort serverRegistry,
      IrcSessionRuntimeConfigPort runtimeConfig,
      ServerTreeChannelStateConfigPort channelStateConfig,
      ConnectionCoordinator connectionCoordinator,
      IgnoreListQueryPort ignoreList,
      UserhostQueryService userhostQueryService,
      UserInfoEnrichmentService userInfoEnrichmentService,
      TargetChatHistoryPort targetChatHistoryPort,
      TargetLogMaintenancePort targetLogMaintenancePort,
      @Qualifier(ExecutorConfig.TARGET_COORDINATOR_MAINTENANCE_EXECUTOR)
          ExecutorService maintenanceExec,
      @Qualifier(ExecutorConfig.TARGET_COORDINATOR_USERS_REFRESH_SCHEDULER)
          ScheduledExecutorService usersRefreshExec,
      OutboundBackendCapabilityPolicy backendCapabilityPolicy) {
    this.ui = Objects.requireNonNull(ui, "ui");
    this.userListStore = Objects.requireNonNull(userListStore, "userListStore");
    this.targetMembership = Objects.requireNonNull(targetMembership, "targetMembership");
    this.bouncerPlayback = Objects.requireNonNull(bouncerPlayback, "bouncerPlayback");
    this.serverRegistry = Objects.requireNonNull(serverRegistry, "serverRegistry");
    this.runtimeConfig = Objects.requireNonNull(runtimeConfig, "runtimeConfig");
    this.channelStateConfig = requireChannelStateConfig(runtimeConfig, channelStateConfig);
    this.connectionCoordinator =
        Objects.requireNonNull(connectionCoordinator, "connectionCoordinator");
    this.ignoreList = Objects.requireNonNull(ignoreList, "ignoreList");
    this.userhostQueryService =
        Objects.requireNonNull(userhostQueryService, "userhostQueryService");
    this.userInfoEnrichmentService =
        Objects.requireNonNull(userInfoEnrichmentService, "userInfoEnrichmentService");
    this.targetChatHistoryPort =
        Objects.requireNonNull(targetChatHistoryPort, "targetChatHistoryPort");
    this.targetLogMaintenancePort =
        Objects.requireNonNull(targetLogMaintenancePort, "targetLogMaintenancePort");
    this.maintenanceExec = Objects.requireNonNull(maintenanceExec, "maintenanceExec");
    this.usersRefreshExec = Objects.requireNonNull(usersRefreshExec, "usersRefreshExec");
    this.backendCapabilityPolicy = backendCapabilityPolicy;
  }

  @PreDestroy
  void shutdown() {
    disposables.dispose();
  }

  public void clearLog(TargetRef target) {
    if (target == null) return;
    // Requested scope: channels + status only.
    if (!(target.isChannel() || target.isStatus())) return;

    ensureTargetExists(target);
    // Immediate UI reset on EDT (caller is already on EDT via IrcMediator subscription).
    ui.clearTranscript(target);
    ui.clearUnread(target);
    targetChatHistoryPort.reset(target);

    // DB purge off the EDT.
    maintenanceExec.submit(
        () -> {
          try {
            targetLogMaintenancePort.clearTarget(target);
          } catch (Throwable t) {
            log.warn("[ircafe] Clear log failed for {}", target, t);
          }
        });
  }

  @Override
  public TargetRef getActiveTarget() {
    return activeTarget;
  }

  public void openPrivateConversation(PrivateMessageRequest req) {
    if (req == null) return;
    String sid = Objects.toString(req.serverId(), "").trim();
    String nick = Objects.toString(req.nick(), "").trim();
    if (sid.isEmpty() || nick.isEmpty()) return;

    TargetRef pm = new TargetRef(sid, nick);
    clearClosedPrivateTargetByUser(pm);
    ensureTargetExists(pm);
    ui.selectTarget(pm);
  }

  public void onTargetActivated(TargetRef target) {
    if (target == null) return;
    if (isClosedPrivateTargetByUser(target)) return;
    if (isClosedChannelByUser(target)) return;

    ensureTargetExists(target);
    // Do NOT change the main Chat dock's displayed transcript.
    // Only update the active target for input + status/users panels.
    applyTargetContext(target);
  }

  public void onTargetSelected(TargetRef target) {
    if (target == null) return;
    if (isClosedPrivateTargetByUser(target)) return;
    if (isClosedChannelByUser(target)) return;

    ensureTargetExists(target);

    // Load history into an empty transcript before showing it (async; won't block the EDT).
    targetChatHistoryPort.onTargetSelected(target);

    // Selection in the server tree drives what the main Chat dock is displaying.
    ui.setChatActiveTarget(target);

    // And it also sets the active target used by input + status/users panels.
    applyTargetContext(target);
  }

  public void onServerDisconnected(String serverId) {
    String sid = Objects.toString(serverId, "").trim();
    if (sid.isEmpty()) return;

    userListStore.clearServer(sid);
    userhostQueryService.clearServer(sid);
    userInfoEnrichmentService.clearServer(sid);
    closedPrivateTargetsByUser.removeIf(t -> t != null && Objects.equals(t.serverId(), sid));
    if (activeTarget != null && Objects.equals(activeTarget.serverId(), sid)) {
      ui.setStatusBarCounts(0, 0);
      ui.setUsersNicks(List.of());
    }
  }

  public void onNickListUpdated(String serverId, IrcEvent.NickListUpdated ev) {
    prepareNickListUpdated(serverId, ev);
    finishNickListUpdated(serverId, ev);
  }

  public void prepareNickListUpdated(String serverId, IrcEvent.NickListUpdated ev) {
    if (ev == null) return;
    String sid = Objects.toString(serverId, "").trim();
    if (sid.isEmpty()) return;

    userListStore.put(sid, ev.channel(), ev.nicks());

    // User info enrichment (fallback): keep a server-wide roster snapshot and enqueue lightweight
    // USERHOST probes for nicks with missing hostmask/away info. This is a no-op unless the
    // feature is enabled in Preferences.
    updateEnrichmentFromRoster(sid, ev.channel(), ev.nicks());
  }

  public void finishNickListUpdated(String serverId, IrcEvent.NickListUpdated ev) {
    if (ev == null) return;
    String sid = Objects.toString(serverId, "").trim();
    if (sid.isEmpty()) return;

    if (activeTarget != null
        && Objects.equals(activeTarget.serverId(), sid)
        && activeTarget.matches(ev.channel())) {
      ui.setUsersNicks(ev.nicks());
      ui.setStatusBarCounts(ev.totalUsers(), ev.operatorCount());

      // If hostmask-based ignores exist, opportunistically resolve missing hostmasks.
      maybeRequestMissingHostmasks(sid, ev.nicks());
    }
  }

  /**
   * Passive hostmask capture: when we observe a user's hostmask from a server prefix, enrich the
   * cached roster so ignore markers can reflect hostmask-based ignores even if NAMES didn't provide
   * user@host.
   */
  public void onUserHostmaskObserved(String serverId, IrcEvent.UserHostmaskObserved ev) {
    if (ev == null) return;
    String sid = Objects.toString(serverId, "").trim();
    if (sid.isEmpty()) return;

    java.util.Set<String> changedChannels =
        userListStore.updateHostmaskAcrossChannels(sid, ev.nick(), ev.hostmask());
    if (changedChannels.isEmpty()) return;
    if (activeTarget != null
        && Objects.equals(activeTarget.serverId(), sid)
        && activeTarget.isChannel()
        && changedChannels.contains(activeTarget.key())) {
      scheduleActiveUsersRefresh(sid, activeTarget.target());
    }
  }

  /**
   * Handles IRCv3 CHGHOST as an identity refresh signal for roster metadata.
   *
   * @return true if this nick is known in any roster (whether or not metadata changed)
   */
  public boolean onUserHostChanged(String serverId, IrcEvent.UserHostChanged ev) {
    if (ev == null) return false;
    String sid = Objects.toString(serverId, "").trim();
    if (sid.isEmpty()) return false;

    String nick = Objects.toString(ev.nick(), "").trim();
    String user = Objects.toString(ev.user(), "").trim();
    String host = Objects.toString(ev.host(), "").trim();
    if (nick.isEmpty()) return false;

    java.util.Set<String> changedChannels = java.util.Set.of();
    if (!user.isEmpty() && !host.isEmpty()) {
      String hostmask = nick + "!" + user + "@" + host;
      changedChannels = userListStore.updateHostmaskAcrossChannels(sid, nick, hostmask);
    }

    if (activeTarget != null
        && Objects.equals(activeTarget.serverId(), sid)
        && activeTarget.isChannel()
        && changedChannels.contains(activeTarget.key())) {
      scheduleActiveUsersRefresh(sid, activeTarget.target());
    }

    return !changedChannels.isEmpty() || userListStore.isNickPresentOnServer(sid, nick);
  }

  public void onUserAwayStateObserved(String serverId, IrcEvent.UserAwayStateObserved ev) {
    if (ev == null) return;
    String sid = Objects.toString(serverId, "").trim();
    if (sid.isEmpty()) return;

    String msg = ev.awayMessage();
    java.util.Set<String> changedChannels =
        userListStore.updateAwayStateAcrossChannels(sid, ev.nick(), ev.awayState(), msg);
    if (changedChannels.isEmpty()) {
      log.debug(
          "Away state observed but no roster entries changed: serverId={} nick={} state={}",
          sid,
          ev.nick(),
          ev.awayState());
      return;
    }
    if (activeTarget != null
        && Objects.equals(activeTarget.serverId(), sid)
        && activeTarget.isChannel()
        && changedChannels.contains(activeTarget.key())) {
      scheduleActiveUsersRefresh(sid, activeTarget.target());
    }
  }

  public void onUserAccountStateObserved(String serverId, IrcEvent.UserAccountStateObserved ev) {
    if (ev == null) return;
    String sid = Objects.toString(serverId, "").trim();
    if (sid.isEmpty()) return;

    java.util.Set<String> changedChannels =
        userListStore.updateAccountAcrossChannels(
            sid, ev.nick(), ev.accountState(), ev.accountName());
    if (changedChannels.isEmpty()) {
      log.debug(
          "Account state observed but no roster entries changed: serverId={} nick={} state={} account={}",
          sid,
          ev.nick(),
          ev.accountState(),
          ev.accountName());
      return;
    }

    if (activeTarget != null
        && Objects.equals(activeTarget.serverId(), sid)
        && activeTarget.isChannel()
        && changedChannels.contains(activeTarget.key())) {
      scheduleActiveUsersRefresh(sid, activeTarget.target());
    }
  }

  /**
   * Handles IRCv3 SETNAME as an identity refresh signal for roster metadata.
   *
   * @return true if this nick is known in any roster (whether or not metadata changed)
   */
  public boolean onUserSetNameObserved(String serverId, IrcEvent.UserSetNameObserved ev) {
    if (ev == null) return false;
    String sid = Objects.toString(serverId, "").trim();
    if (sid.isEmpty()) return false;

    String nick = Objects.toString(ev.nick(), "").trim();
    if (nick.isEmpty()) return false;
    String realName = Objects.toString(ev.realName(), "").trim();
    boolean matrixDisplayNameObserved = looksLikeMatrixUserId(nick) && !realName.isEmpty();

    java.util.Set<String> changedChannels =
        userListStore.updateRealNameAcrossChannels(sid, nick, ev.realName());
    if (matrixDisplayNameObserved) {
      ui.refreshMatrixTranscriptDisplayName(sid, nick);
    }
    TargetRef at = activeTarget;
    boolean activeMatrixIdentityRefresh =
        at != null
            && Objects.equals(at.serverId(), sid)
            && at.isChannel()
            && matrixDisplayNameObserved;
    if (at != null
        && Objects.equals(at.serverId(), sid)
        && at.isChannel()
        && (changedChannels.contains(at.key()) || activeMatrixIdentityRefresh)) {
      scheduleActiveUsersRefresh(sid, at.target());
    }

    return !changedChannels.isEmpty() || userListStore.isNickPresentOnServer(sid, nick);
  }

  /** Channel targets where this nick is currently present in our cached roster for the server. */
  public List<TargetRef> sharedChannelTargetsForNick(String serverId, String nick) {
    String sid = Objects.toString(serverId, "").trim();
    String n = Objects.toString(nick, "").trim();
    if (sid.isEmpty() || n.isEmpty()) return List.of();

    Set<String> channels = userListStore.channelsContainingNick(sid, n);
    if (channels.isEmpty()) return List.of();

    java.util.ArrayList<TargetRef> out = new java.util.ArrayList<>(channels.size());
    for (String ch : channels) {
      if (ch == null || ch.isBlank()) continue;
      out.add(new TargetRef(sid, ch));
    }
    if (out.isEmpty()) return List.of();
    out.sort(Comparator.comparing(TargetRef::key));
    return List.copyOf(out);
  }

  public void refreshInputEnabledForActiveTarget() {
    if (activeTarget == null) {
      ui.setInputEnabled(false);
      return;
    }
    if (activeTarget.isUiOnly()) {
      ui.setInputEnabled(false);
      return;
    }
    if (activeTarget.isChannel() && ui.isChannelDisconnected(activeTarget)) {
      ui.setInputEnabled(false);
      return;
    }
    ui.setInputEnabled(connectionCoordinator.isConnected(activeTarget.serverId()));
  }

  /**
   * Marks a channel as attached when we observe live channel activity.
   *
   * <p>This is primarily used for backends that can surface channel traffic without an explicit
   * join event during initial sync. User-detached channels remain detached.
   */
  public void onChannelActivityObserved(String serverId, String channel) {
    String sid = Objects.toString(serverId, "").trim();
    String ch = Objects.toString(channel, "").trim();
    if (sid.isEmpty() || ch.isEmpty()) return;

    TargetRef target = new TargetRef(sid, ch);
    if (!target.isChannel()) return;

    ensureTargetExists(target);
    if (detachedChannelsByUserOrKick.contains(target) || bouncerDetachedChannels.contains(target)) {
      return;
    }
    if (!ui.isChannelDisconnected(target)) return;

    ui.setChannelDisconnected(target, false);
    if (Objects.equals(activeTarget, target)) {
      applyTargetContext(target);
      ui.setChatActiveTarget(target);
    }
  }

  @Override
  public TargetRef safeStatusTarget() {
    if (activeTarget != null && !activeTarget.isApplicationServer()) {
      return new TargetRef(activeTarget.serverId(), "status");
    }
    String sid = serverRegistry.serverIds().stream().findFirst().orElse("default");
    return new TargetRef(sid, "status");
  }

  public void closeTarget(TargetRef target) {
    if (target == null || target.isStatus() || target.isUiOnly()) return;

    if (target.isChannel()) {
      disconnectChannel(target);
      return;
    }

    String sid = Objects.toString(target.serverId(), "").trim();
    if (sid.isEmpty()) return;

    TargetRef status = new TargetRef(sid, "status");
    ensureTargetExists(status);
    // Append before displaying status: Swing rebuilds complex-text views on the first insert
    // after a document swap, which would reshape the entire status history a second time.
    ui.appendStatus(status, "(ui)", "Closed " + target.target());
    if (Objects.equals(activeTarget, target)) {
      // Make close deterministic for an active PM/channel: switch coordinator + chat context
      // to status before events from focus/selection can replay the closing target.
      applyTargetContext(status);
      ui.setChatActiveTarget(status);
      ui.selectTarget(status);
    }

    markClosedPrivateTargetByUser(target);
    targetChatHistoryPort.reset(target);
    ui.closeTarget(target);
  }

  /**
   * Fully close a channel target.
   *
   * <p>Unlike detach, this removes the channel target from the tree/transcript and removes it from
   * persisted joined-channel state.
   */
  public void closeChannel(TargetRef target) {
    closeChannel(target, null);
  }

  public void closeChannel(TargetRef target, String reason) {
    closeChannel(target, reason, false);
  }

  /** Requests an upstream PART even when the local buffer is detached or disconnected. */
  public void partChannel(TargetRef target, String reason) {
    closeChannel(target, reason, true);
  }

  private void closeChannel(TargetRef target, String reason, boolean explicitPart) {
    if (target == null || !target.isChannel()) return;

    String sid = Objects.toString(target.serverId(), "").trim();
    if (sid.isEmpty()) return;
    String msg = Objects.toString(reason, "").trim();

    TargetRef status = new TargetRef(sid, "status");
    ensureTargetExists(status);
    ensureTargetExists(target);
    boolean detached = ui.isChannelDisconnected(target);
    boolean connected = connectionCoordinator.isConnected(sid);
    boolean shouldPart = connected && (explicitPart || !detached);

    // Guard against stale tree selection/activation events racing behind the close action only
    // when a live PART is still in flight. Local-only closes may be deliberately reopened by a
    // later explicit selection.
    if (shouldPart) {
      channelsClosedByUser.add(target);
    } else {
      channelsClosedByUser.remove(target);
    }
    locallyDetachedChannelsByUser.remove(target);

    // Prepare the status line while its transcript is still hidden to avoid a second full
    // complex-text layout immediately after switching away from the closing channel.
    ui.appendStatus(status, "(ui)", "Closed " + target.target());
    if (Objects.equals(activeTarget, target)) {
      applyTargetContext(status);
      ui.setChatActiveTarget(status);
      ui.selectTarget(status);
    }

    detachedChannelsByUserOrKick.remove(target);
    bouncerDetachedChannels.remove(target);
    runtimeConfig.forgetJoinedChannel(sid, target.target());
    syncRuntimeAutoJoinForReconnect(sid);
    userListStore.clear(sid, target.target());
    targetChatHistoryPort.reset(target);
    ui.closeTarget(target);

    if (!shouldPart) return;
    disposables.add(
        targetMembership
            .partChannel(sid, target.target(), msg.isEmpty() ? null : msg)
            .subscribe(
                () -> {}, err -> ui.appendError(status, "(part-error)", String.valueOf(err))));
  }

  public void disconnectChannel(TargetRef target) {
    disconnectChannel(target, null);
  }

  public void disconnectChannel(TargetRef target, String reason) {
    if (target == null || !target.isChannel()) return;

    String sid = Objects.toString(target.serverId(), "").trim();
    if (sid.isEmpty()) return;

    TargetRef status = new TargetRef(sid, "status");
    ensureTargetExists(status);
    ensureTargetExists(target);
    String msg = Objects.toString(reason, "").trim();
    boolean connected = connectionCoordinator.isConnected(sid);

    channelsClosedByUser.remove(target);
    locallyDetachedChannelsByUser.add(target);
    rememberChannelAutoReattachPreference(sid, target.target(), false);
    detachedChannelsByUserOrKick.add(target);
    bouncerDetachedChannels.remove(target);
    ui.setChannelDisconnected(target, true);
    userListStore.clear(sid, target.target());

    if (Objects.equals(activeTarget, target)) {
      applyTargetContext(target);
      ui.setChatActiveTarget(target);
    }

    if (!connected) {
      ui.appendStatus(status, "(disconnect)", "Disconnected from " + target.target());
      return;
    }

    disposables.add(
        targetMembership
            .partChannel(sid, target.target(), msg.isEmpty() ? null : msg)
            .subscribe(
                () -> {}, err -> ui.appendError(status, "(part-error)", String.valueOf(err))));
  }

  public void bouncerDetachChannel(TargetRef target) {
    if (target == null || !target.isChannel()) return;

    String sid = Objects.toString(target.serverId(), "").trim();
    if (sid.isEmpty()) return;

    TargetRef status = new TargetRef(sid, "status");
    ensureTargetExists(status);
    ensureTargetExists(target);

    if (!supportsBouncerDetach(sid)) {
      disconnectChannel(target);
      return;
    }

    channelsClosedByUser.remove(target);
    locallyDetachedChannelsByUser.add(target);
    rememberChannelAutoReattachPreference(sid, target.target(), false);
    detachedChannelsByUserOrKick.remove(target);
    bouncerDetachedChannels.add(target);
    ui.setChannelDisconnected(target, true);
    userListStore.clear(sid, target.target());

    if (Objects.equals(activeTarget, target)) {
      applyTargetContext(target);
      ui.setChatActiveTarget(target);
    }

    if (!connectionCoordinator.isConnected(sid)) {
      ui.appendStatus(status, "(disconnect)", "Disconnected from " + target.target());
      return;
    }

    disposables.add(
        bouncerDetach(sid, target.target())
            .subscribe(
                () -> {}, err -> ui.appendError(status, "(detach-error)", String.valueOf(err))));
  }

  public void joinChannel(TargetRef target) {
    if (target == null || !target.isChannel()) return;

    String sid = Objects.toString(target.serverId(), "").trim();
    if (sid.isEmpty()) return;
    boolean connected = connectionCoordinator.isConnected(sid);

    if (connected && ui.hasTarget(target) && !ui.isChannelDisconnected(target)) {
      channelsClosedByUser.remove(target);
      locallyDetachedChannelsByUser.remove(target);
      rememberChannelAutoReattachPreference(sid, target.target(), true);
      if (!isQuasselCoreServer(sid)) {
        runtimeConfig.rememberJoinedChannel(sid, target.target());
        syncRuntimeAutoJoinForReconnect(sid);
      }
      applyTargetContext(target);
      ui.setChatActiveTarget(target);
      ui.selectTarget(target);
      return;
    }

    TargetRef status = new TargetRef(sid, "status");
    ensureTargetExists(status);
    ensureTargetExists(target);

    channelsClosedByUser.remove(target);
    locallyDetachedChannelsByUser.remove(target);
    rememberChannelAutoReattachPreference(sid, target.target(), true);
    if (!isQuasselCoreServer(sid)) {
      runtimeConfig.rememberJoinedChannel(sid, target.target());
      syncRuntimeAutoJoinForReconnect(sid);
    }
    detachedChannelsByUserOrKick.remove(target);
    bouncerDetachedChannels.remove(target);
    // Keep detached until JOIN is confirmed by the server.
    ui.setChannelDisconnected(target, true);

    if (!connected) {
      ui.appendStatus(status, "(conn)", "Not connected (join queued in config only)");
      return;
    }

    disposables.add(
        targetMembership
            .joinChannel(sid, target.target())
            .subscribe(
                () -> {},
                err -> {
                  detachedChannelsByUserOrKick.add(target);
                  bouncerDetachedChannels.remove(target);
                  ui.appendError(status, "(join-error)", String.valueOf(err));
                }));
  }

  /**
   * Close a channel target locally without sending PART.
   *
   * <p>Used when the server already ended our membership (e.g. remote PART/KICK).
   */
  public void closeChannelLocally(String serverId, String channel) {
    onChannelMembershipLost(serverId, channel, true, "Channel closed.");
  }

  public void onChannelMembershipLost(String serverId, String channel, boolean suppressAutoRejoin) {
    onChannelMembershipLost(serverId, channel, suppressAutoRejoin, null);
  }

  public void onChannelMembershipLost(
      String serverId, String channel, boolean suppressAutoRejoin, String warningReason) {
    String sid = Objects.toString(serverId, "").trim();
    String ch = Objects.toString(channel, "").trim();
    if (sid.isEmpty() || ch.isEmpty()) return;
    TargetRef target = new TargetRef(sid, ch);
    if (!target.isChannel()) return;
    boolean alreadyDetached = detachedChannelsByUserOrKick.contains(target);

    if (channelsClosedByUser.remove(target)) {
      detachedChannelsByUserOrKick.remove(target);
      locallyDetachedChannelsByUser.remove(target);
      bouncerDetachedChannels.remove(target);
      userListStore.clear(sid, ch);
      return;
    }

    if (suppressAutoRejoin) detachedChannelsByUserOrKick.add(target);
    else detachedChannelsByUserOrKick.remove(target);

    ensureTargetExists(target);
    String warning = "";
    if (!alreadyDetached) {
      warning = normalizeDisconnectedWarning(warningReason);
      if (warning.isEmpty()) warning = "Disconnected by server.";
    }
    if (warning.isEmpty()) {
      ui.setChannelDisconnected(target, true);
    } else {
      ui.setChannelDisconnected(target, true, warning);
    }
    userListStore.clear(sid, ch);

    if (Objects.equals(activeTarget, target)) {
      applyTargetContext(target);
      ui.setChatActiveTarget(target);
    }
  }

  /**
   * @return true when we should treat this join as active membership; false means we intentionally
   *     remain detached and immediately part again.
   */
  public boolean onJoinedChannel(String serverId, String channel) {
    String sid = Objects.toString(serverId, "").trim();
    String ch = Objects.toString(channel, "").trim();
    if (sid.isEmpty() || ch.isEmpty()) return false;

    TargetRef target = new TargetRef(sid, ch);
    if (!target.isChannel()) return false;

    channelsClosedByUser.remove(target);
    ensureTargetExists(target);
    TargetRef status = new TargetRef(sid, "status");
    ensureTargetExists(status);

    if (bouncerDetachedChannels.remove(target)) {
      detachedChannelsByUserOrKick.remove(target);
      locallyDetachedChannelsByUser.remove(target);
      rememberChannelAutoReattachPreference(sid, ch, true);
      ui.setChannelDisconnected(target, false);
      if (Objects.equals(activeTarget, target)) {
        applyTargetContext(target);
        ui.setChatActiveTarget(target);
      }
      return true;
    }

    if (detachedChannelsByUserOrKick.contains(target)) {
      if (locallyDetachedChannelsByUser.remove(target)) {
        // A fresh self JOIN after a locally detached channel usually came from another client.
        detachedChannelsByUserOrKick.remove(target);
        rememberChannelAutoReattachPreference(sid, ch, true);
        ui.setChannelDisconnected(target, false);
        if (Objects.equals(activeTarget, target)) {
          applyTargetContext(target);
          ui.setChatActiveTarget(target);
        }
        return true;
      }

      ui.setChannelDisconnected(target, true);
      userListStore.clear(sid, ch);

      if (connectionCoordinator.isConnected(sid)) {
        disposables.add(
            targetMembership
                .partChannel(sid, ch)
                .subscribe(
                    () -> {}, err -> ui.appendError(status, "(part-error)", String.valueOf(err))));
      }
      if (Objects.equals(activeTarget, target)) {
        applyTargetContext(target);
        ui.setChatActiveTarget(target);
      }
      return false;
    }

    detachedChannelsByUserOrKick.remove(target);
    locallyDetachedChannelsByUser.remove(target);
    rememberChannelAutoReattachPreference(sid, ch, true);
    ui.setChannelDisconnected(target, false);
    if (Objects.equals(activeTarget, target)) {
      applyTargetContext(target);
      ui.setChatActiveTarget(target);
    }
    return true;
  }

  public void syncRuntimeAutoJoinForReconnect(String serverId) {
    String sid = Objects.toString(serverId, "").trim();
    if (sid.isEmpty() || isQuasselCoreServer(sid)) return;
    try {
      serverRegistry.syncRuntimeAutoJoin(sid, runtimeConfig.readJoinedChannels(sid));
    } catch (Exception ignored) {
    }
  }

  private boolean supportsBouncerDetach(String serverId) {
    String sid = Objects.toString(serverId, "").trim();
    if (sid.isEmpty()) return false;
    return bouncerPlayback.isSojuBouncerAvailable(sid) || bouncerPlayback.isZncBouncerDetected(sid);
  }

  private boolean isQuasselCoreServer(String serverId) {
    String sid = Objects.toString(serverId, "").trim();
    if (sid.isEmpty()) return false;
    if (backendCapabilityPolicy != null) {
      return backendCapabilityPolicy.supportsQuasselCoreCommands(sid);
    }
    try {
      var configured = serverRegistry.find(sid);
      if (configured == null || configured.isEmpty()) return false;
      return IrcProperties.Server.Backend.QUASSEL_CORE
          .token()
          .equals(configured.orElseThrow().backendId());
    } catch (Exception ignored) {
      return false;
    }
  }

  private static ServerTreeChannelStateConfigPort requireChannelStateConfig(
      IrcSessionRuntimeConfigPort runtimeConfig,
      ServerTreeChannelStateConfigPort channelStateConfig) {
    if (channelStateConfig != null) {
      return channelStateConfig;
    }
    if (runtimeConfig instanceof ServerTreeChannelStateConfigPort port) {
      return port;
    }
    throw new IllegalArgumentException("channelStateConfig");
  }

  private void rememberChannelAutoReattachPreference(
      String serverId, String channel, boolean autoReattach) {
    String sid = Objects.toString(serverId, "").trim();
    String ch = Objects.toString(channel, "").trim();
    if (sid.isEmpty() || ch.isEmpty()) return;
    try {
      channelStateConfig.rememberServerTreeChannelAutoReattach(sid, ch, autoReattach);
    } catch (Exception ignored) {
    }
  }

  private Completable bouncerDetach(String serverId, String channel) {
    String sid = Objects.toString(serverId, "").trim();
    String ch = Objects.toString(channel, "").trim();
    if (sid.isEmpty() || ch.isEmpty()) {
      return Completable.error(new IllegalArgumentException("serverId/channel is blank"));
    }
    if (bouncerPlayback.isSojuBouncerAvailable(sid)) {
      return targetMembership.partChannel(sid, ch, "detach");
    }
    if (bouncerPlayback.isZncBouncerDetected(sid)) {
      return targetMembership.sendRaw(sid, "DETACH " + ch);
    }
    return targetMembership.partChannel(sid, ch, null);
  }

  private void applyTargetContext(TargetRef target) {
    if (target == null) return;

    this.activeTarget = target;
    String statusBarChannel = target.target();
    if (target.isNotifications()) {
      statusBarChannel = "Notifications";
    } else if (target.isChannelList()) {
      statusBarChannel = "Channel List";
    } else if (target.isMemoServ()) {
      statusBarChannel = "MemoServ";
    } else if (target.isWeechatFilters()) {
      statusBarChannel = "Filters";
    } else if (target.isIgnores()) {
      statusBarChannel = "Ignores";
    } else if (target.isDccTransfers()) {
      statusBarChannel = "DCC Transfers";
    } else if (target.isMonitorGroup()) {
      statusBarChannel = "Monitor";
    } else if (target.isInterceptorsGroup()) {
      statusBarChannel = "Interceptors";
    } else if (target.isApplicationUnhandledErrors()) {
      statusBarChannel = "Unhandled Errors";
    } else if (target.isApplicationAssertjSwing()) {
      statusBarChannel = "AssertJ Swing";
    } else if (target.isApplicationJhiccup()) {
      statusBarChannel = "jHiccup";
    } else if (target.isApplicationJfr()) {
      statusBarChannel = "JFR";
    } else if (target.isApplicationSpring()) {
      statusBarChannel = "Spring";
    } else if (target.isApplicationTerminal()) {
      statusBarChannel = "Terminal";
    } else if (target.isLogViewer()) {
      statusBarChannel = "Log Viewer";
    } else if (target.isInterceptor()) {
      statusBarChannel = "Interceptor";
    }
    ui.setStatusBarChannel(statusBarChannel);
    ui.setStatusBarServer(serverDisplay(target.serverId()));
    ui.setUsersChannel(target);
    if (target.isChannel()) {
      if (ui.isChannelDisconnected(target)) {
        ui.setStatusBarCounts(0, 0);
        ui.setUsersNicks(List.of());
      } else {
        List<IrcEvent.NickInfo> cached = userListStore.get(target.serverId(), target.target());
        ui.setUsersNicks(cached);
        ui.setStatusBarCounts(
            cached.size(), (int) cached.stream().filter(TargetCoordinator::isOperatorLike).count());
        maybeRequestMissingHostmasks(target.serverId(), cached);
        updateEnrichmentFromRoster(target.serverId(), target.target(), cached);
        if (cached.isEmpty() && connectionCoordinator.isConnected(target.serverId())) {
          disposables.add(
              targetMembership
                  .requestNames(target.serverId(), target.target())
                  .subscribe(
                      () -> {},
                      err ->
                          ui.appendError(
                              safeStatusTarget(), "(names-error)", String.valueOf(err))));
        }
      }
    } else {
      ui.setStatusBarCounts(0, 0);
      ui.setUsersNicks(List.of());
    }
    String currentNick = targetMembership.currentNick(target.serverId()).orElse("");
    ui.setStatusBarIdentity(target.serverId(), currentNick, "");
    if (!currentNick.isBlank()) {
      ui.setChatCurrentNick(target.serverId(), currentNick);
    }

    ui.clearUnread(target);
    refreshInputEnabledForActiveTarget();
  }

  private void updateEnrichmentFromRoster(
      String serverId, String channel, List<IrcEvent.NickInfo> nicks) {
    String sid = Objects.toString(serverId, "").trim();
    if (sid.isEmpty()) return;
    userInfoEnrichmentService.setRosterSnapshot(sid, userListStore.getServerNicks(sid));

    if (nicks == null || nicks.isEmpty()) return;

    boolean isActiveChannel =
        activeTarget != null
            && Objects.equals(activeTarget.serverId(), sid)
            && activeTarget.isChannel()
            && activeTarget.matches(Objects.toString(channel, "").trim());

    java.util.ArrayList<String> userhostCandidates = new java.util.ArrayList<>();
    java.util.ArrayList<String> whoisUnknownAccountCandidates = new java.util.ArrayList<>();

    String self = targetMembership.currentNick(sid).orElse("");

    for (IrcEvent.NickInfo ni : nicks) {
      if (ni == null) continue;
      String nick = Objects.toString(ni.nick(), "").trim();
      if (nick.isEmpty()) continue;
      if (!self.isBlank() && Objects.equals(self, nick)) continue;

      boolean missingHostmask = !isUsefulHostmask(Objects.toString(ni.hostmask(), "").trim());
      boolean missingAway = ni.awayState() == IrcEvent.AwayState.UNKNOWN;
      boolean missingAccount = ni.accountState() == IrcEvent.AccountState.UNKNOWN;

      if (missingHostmask || missingAway) {
        userhostCandidates.add(nick);
      }
      if (isActiveChannel && missingAccount) {
        whoisUnknownAccountCandidates.add(nick);
      }
    }

    boolean whoxForAccountEnabled =
        isActiveChannel && userInfoEnrichmentService.shouldUseWhoxForChannelScan(sid);
    boolean wantWhoxForAccount =
        whoxForAccountEnabled
            && !whoisUnknownAccountCandidates.isEmpty()
            && shouldWhoChannelScan(nicks.size(), whoisUnknownAccountCandidates.size());

    boolean wantWhoChannelForUserhost =
        isActiveChannel
            && !userhostCandidates.isEmpty()
            && shouldWhoChannelScan(nicks.size(), userhostCandidates.size());

    if (wantWhoxForAccount || wantWhoChannelForUserhost) {
      userInfoEnrichmentService.enqueueWhoChannelPrioritized(sid, channel);
    } else if (!userhostCandidates.isEmpty()) {
      userInfoEnrichmentService.enqueueUserhost(sid, userhostCandidates);
    }

    if (whoisUnknownAccountCandidates.isEmpty()) return;

    if (wantWhoxForAccount) return;
    final int MAX_WHOIS_ENQUEUE = 10;
    final int MIN_WHOIS_TRICKLE = 2;
    final java.time.Duration RECENT_WINDOW = java.time.Duration.ofMinutes(30);
    java.time.Instant now = java.time.Instant.now();

    java.util.HashMap<String, java.time.Instant> lastByNick = new java.util.HashMap<>();
    java.util.ArrayList<String> recent = new java.util.ArrayList<>();
    java.util.ArrayList<String> other = new java.util.ArrayList<>();

    for (String nick : whoisUnknownAccountCandidates) {
      java.time.Instant last = userInfoEnrichmentService.lastActiveAt(sid, nick);
      if (last != null) {
        lastByNick.put(nick, last);
        if (java.time.Duration.between(last, now).compareTo(RECENT_WINDOW) <= 0) {
          recent.add(nick);
          continue;
        }
      }
      other.add(nick);
    }

    recent.sort((a, b) -> lastByNick.get(b).compareTo(lastByNick.get(a)));

    java.util.ArrayList<String> selected = new java.util.ArrayList<>(MAX_WHOIS_ENQUEUE);
    for (String nick : recent) {
      if (selected.size() >= MAX_WHOIS_ENQUEUE) break;
      selected.add(nick);
    }
    for (String nick : other) {
      if (selected.size() >= MAX_WHOIS_ENQUEUE) break;
      if (selected.size() >= MIN_WHOIS_TRICKLE && !recent.isEmpty()) break;
      selected.add(nick);
      if (selected.size() >= MIN_WHOIS_TRICKLE && recent.isEmpty()) break;
    }

    if (!selected.isEmpty()) {
      userInfoEnrichmentService.enqueueWhoisPrioritized(sid, selected);
    }
  }

  private static boolean shouldWhoChannelScan(int rosterSize, int missingCount) {
    if (rosterSize <= 0) return false;
    if (missingCount <= 0) return false;
    if (missingCount < 20) return false;

    double ratio = (double) missingCount / (double) rosterSize;
    return ratio >= 0.35 || missingCount >= 50;
  }

  /**
   * This is deliberately conservative and relies on {@link UserhostQueryService} for anti-flood
   * behavior.
   */
  private void maybeRequestMissingHostmasks(String serverId, List<IrcEvent.NickInfo> nicks) {
    String sid = Objects.toString(serverId, "").trim();
    if (sid.isEmpty()) return;
    if (!connectionCoordinator.isConnected(sid)) return;
    if (nicks == null || nicks.isEmpty()) return;
    if (!hasHostmaskDependentIgnores(sid)) return;

    java.util.ArrayList<String> missing = new java.util.ArrayList<>();
    for (IrcEvent.NickInfo ni : nicks) {
      if (ni == null) continue;
      String nick = Objects.toString(ni.nick(), "").trim();
      if (nick.isEmpty()) continue;

      String hm = Objects.toString(ni.hostmask(), "").trim();
      if (isUsefulHostmask(hm)) continue;

      missing.add(nick);
    }
    if (missing.isEmpty()) return;

    userhostQueryService.enqueue(sid, missing);
  }

  private boolean hasHostmaskDependentIgnores(String serverId) {
    for (String m : ignoreList.listMasks(serverId)) {
      if (maskDependsOnUserOrHost(m)) return true;
    }
    for (String m : ignoreList.listSoftMasks(serverId)) {
      if (maskDependsOnUserOrHost(m)) return true;
    }
    return false;
  }

  private static boolean maskDependsOnUserOrHost(String mask) {
    String m = Objects.toString(mask, "").trim();
    if (m.isEmpty()) return false;
    int bang = m.indexOf('!');
    int at = m.indexOf('@');
    if (bang < 0 || at < 0 || at <= bang) return false;

    String ident = m.substring(bang + 1, at).trim();
    String host = m.substring(at + 1).trim();
    boolean identUnknown = ident.isEmpty() || "*".equals(ident);
    boolean hostUnknown = host.isEmpty() || "*".equals(host);
    return !(identUnknown && hostUnknown);
  }

  private static boolean isUsefulHostmask(String hostmask) {
    if (hostmask == null) return false;
    String hm = hostmask.trim();
    if (hm.isEmpty()) return false;

    int bang = hm.indexOf('!');
    int at = hm.indexOf('@');
    if (bang <= 0 || at <= bang + 1 || at >= hm.length() - 1) return false;

    String ident = hm.substring(bang + 1, at).trim();
    String host = hm.substring(at + 1).trim();

    boolean identUnknown = ident.isEmpty() || "*".equals(ident);
    boolean hostUnknown = host.isEmpty() || "*".equals(host);
    return !(identUnknown && hostUnknown);
  }

  private static boolean looksLikeMatrixUserId(String token) {
    String value = Objects.toString(token, "").trim();
    if (!value.startsWith("@")) return false;
    int colon = value.indexOf(':');
    return colon > 1 && colon < value.length() - 1;
  }

  private void scheduleActiveUsersRefresh(String serverId, String channel) {
    TargetRef at = activeTarget;
    if (at == null || !at.isChannel()) return;
    if (!Objects.equals(at.serverId(), serverId)) return;
    if (!Objects.equals(at.target(), channel)) return;
    if (!usersRefreshScheduled.compareAndSet(false, true)) return;

    usersRefreshExec.schedule(
        () -> {
          try {
            TargetRef cur = activeTarget;
            if (cur == null || !cur.isChannel()) return;
            if (!Objects.equals(cur.serverId(), serverId)) return;
            if (!Objects.equals(cur.target(), channel)) return;

            List<IrcEvent.NickInfo> cached = userListStore.get(serverId, channel);
            ui.setUsersNicks(cached);

            int ops = 0;
            for (IrcEvent.NickInfo n : cached) {
              if (isOperatorLike(n)) ops++;
            }
            ui.setStatusBarCounts(cached.size(), ops);
          } catch (Throwable t) {
            log.debug("Failed to refresh users list (coalesced)", t);
          } finally {
            usersRefreshScheduled.set(false);
          }
        },
        200,
        TimeUnit.MILLISECONDS);
  }

  private void ensureTargetExists(TargetRef target) {
    ui.ensureTargetExists(target);
  }

  private boolean isClosedChannelByUser(TargetRef target) {
    return target != null && target.isChannel() && channelsClosedByUser.contains(target);
  }

  /**
   * Decide whether an inbound private event may auto-open a user-closed PM target.
   *
   * <p>If the user explicitly closed a PM:
   *
   * <ul>
   *   <li>self-authored events do <em>not</em> reopen it
   *   <li>peer-authored events do reopen it (and clear the closed flag)
   * </ul>
   */
  public boolean allowPrivateAutoOpenFromInbound(TargetRef target, boolean fromSelf) {
    if (!isPrivateTarget(target)) return true;
    if (!closedPrivateTargetsByUser.contains(target)) return true;
    if (fromSelf) return false;
    closedPrivateTargetsByUser.remove(target);
    return true;
  }

  private void markClosedPrivateTargetByUser(TargetRef target) {
    if (!isPrivateTarget(target)) return;
    closedPrivateTargetsByUser.add(target);
  }

  private void clearClosedPrivateTargetByUser(TargetRef target) {
    if (target == null) return;
    closedPrivateTargetsByUser.remove(target);
  }

  private boolean isClosedPrivateTargetByUser(TargetRef target) {
    return isPrivateTarget(target) && closedPrivateTargetsByUser.contains(target);
  }

  private static String normalizeDisconnectedWarning(String warningReason) {
    return Objects.toString(warningReason, "").trim();
  }

  private static boolean isPrivateTarget(TargetRef target) {
    return target != null && !target.isStatus() && !target.isUiOnly() && !target.isChannel();
  }

  private String serverDisplay(String serverId) {
    if (TargetRef.APPLICATION_SERVER_ID.equals(serverId)) {
      return "Application";
    }
    return serverRegistry
        .find(serverId)
        .map(s -> serverId + "  (" + s.host() + ":" + s.port() + ")")
        .orElse(serverId);
  }

  /**
   * pircbotx exposes channel privilege via a prefix (e.g. "@" op, "+" voice). We treat ops as @
   * (op), & (admin), ~ (owner).
   */
  private static boolean isOperatorLike(IrcEvent.NickInfo n) {
    if (n == null) return false;
    String p = n.prefix();
    if (p == null || p.isBlank()) return false;
    return p.contains("@") || p.contains("&") || p.contains("~");
  }
}

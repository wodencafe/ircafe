package cafe.woden.ircclient.app.core;

import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.config.api.ServerRegistryPort;
import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.irc.quassel.control.QuasselCoreControlPort;
import cafe.woden.ircclient.irc.quassel.control.QuasselCoreControlPort.QuasselCoreNetworkSummary;
import cafe.woden.ircclient.irc.quassel.control.QuasselCoreControlPort.QuasselCoreSetupPrompt;
import cafe.woden.ircclient.irc.quassel.control.QuasselCoreControlPort.QuasselCoreSetupRequest;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.util.RxVirtualSchedulers;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Follows a Quassel Core from connecting to being ready.
 *
 * <p>Shows its progress, asks for the first-time setup when the core needs it, and opens the
 * network manager once the core has synced.
 */
final class QuasselSetupCoordinator {
  private static final Logger log = LoggerFactory.getLogger(QuasselSetupCoordinator.class);

  /** What setup needs from the connections. */
  interface Connections {
    /** Takes the server offline until it is set up. */
    void setupRequired(String serverId, String reason);

    void connect(String serverId);
  }

  private final QuasselCoreControlPort quasselControl;
  private final UiPort ui;
  private final ServerRegistryPort serverRegistry;
  private final Predicate<String> isQuasselBackend;
  private final Connections connections;

  private final CompositeDisposable disposables = new CompositeDisposable();
  private final QuasselSetupLifecycleState state = new QuasselSetupLifecycleState();
  private final Set<String> promptSuppressedServers = new HashSet<>();
  private final Set<String> networkManagerQueuedServers = new HashSet<>();

  QuasselSetupCoordinator(
      QuasselCoreControlPort quasselControl,
      UiPort ui,
      ServerRegistryPort serverRegistry,
      Predicate<String> isQuasselBackend,
      Connections connections) {
    this.quasselControl = Objects.requireNonNull(quasselControl, "quasselControl");
    this.ui = Objects.requireNonNull(ui, "ui");
    this.serverRegistry = Objects.requireNonNull(serverRegistry, "serverRegistry");
    this.isQuasselBackend = Objects.requireNonNull(isQuasselBackend, "isQuasselBackend");
    this.connections = Objects.requireNonNull(connections, "connections");
  }

  void shutdown() {
    disposables.dispose();
    promptSuppressedServers.clear();
    networkManagerQueuedServers.clear();
  }

  /** Sets whether the setup dialog stays closed if the core asks for setup. */
  void suppressPrompt(String serverId, boolean suppress) {
    if (suppress) {
      promptSuppressedServers.add(serverId);
    } else {
      promptSuppressedServers.remove(serverId);
    }
  }

  void markSetupSubmitted(String serverId) {
    state.markSetupSubmitted(serverId);
  }

  /** Opens the network manager the next time the server has synced. */
  void queueNetworkManager(String serverId) {
    String sid = Objects.toString(serverId, "").trim();
    if (sid.isEmpty()) return;
    networkManagerQueuedServers.add(sid);
  }

  int setupPendingCount(Collection<String> serverIds) {
    return state.setupPendingCount(serverIds);
  }

  void onDisconnected(String serverId) {
    state.clearFeatureMarker(serverId);
  }

  void forgetServer(String serverId) {
    promptSuppressedServers.remove(serverId);
    networkManagerQueuedServers.remove(serverId);
    state.clearServer(serverId);
  }

  /** Saves the login chosen during setup, so the server can connect with it. */
  void syncQuasselSetupCredentials(String serverId, QuasselCoreSetupRequest request) {
    String sid = Objects.toString(serverId, "").trim();
    if (sid.isEmpty() || request == null) return;

    String login = Objects.toString(request.adminUser(), "").trim();
    String password = Objects.toString(request.adminPassword(), "");
    if (login.isEmpty() || password.isBlank()) return;

    Optional<IrcProperties.Server> current;
    try {
      current = serverRegistry.find(sid);
    } catch (Exception ignored) {
      return;
    }
    if (current == null || current.isEmpty()) return;
    IrcProperties.Server existing = current.orElseThrow();
    if (!isQuasselBackend.test(existing.backendId())) return;

    String existingLogin = Objects.toString(existing.login(), "").trim();
    String existingPassword = Objects.toString(existing.serverPassword(), "");
    if (existingLogin.equals(login) && existingPassword.equals(password)) return;

    IrcProperties.Server updated =
        new IrcProperties.Server(
            existing.id(),
            existing.host(),
            existing.port(),
            existing.tls(),
            password,
            existing.nick(),
            login,
            existing.realName(),
            existing.sasl(),
            existing.nickserv(),
            existing.autoJoin(),
            existing.perform(),
            existing.proxy(),
            existing.backendId(),
            existing.trustAllCertificates());
    serverRegistry.upsert(updated);
  }

  /**
   * Shows a progress update from the core and does what it calls for.
   *
   * @return whether the update was new and understood
   */
  boolean handleUpdate(
      String serverId,
      IrcEvent.ConnectionFeaturesUpdated event,
      TargetRef status,
      TargetRef activeTarget) {
    String sid = Objects.toString(serverId, "").trim();
    if (sid.isEmpty() || event == null) return false;

    Optional<QuasselSetupLifecycleState.FeatureUpdate> featureUpdate =
        state.onFeatureMarker(sid, event.source());
    if (featureUpdate.isEmpty()) return false;
    QuasselSetupLifecycleState.FeatureUpdate update = featureUpdate.orElseThrow();
    String phase = update.phase();
    String detail = update.detail();

    ui.ensureTargetExists(status);
    String message = "";
    boolean prompt = false;
    switch (phase) {
      case "transport-connected" -> message = "Quassel transport connected; negotiating protocol…";
      case "protocol-negotiated" ->
          message = "Quassel protocol negotiated; authenticating core session…";
      case "authenticating" -> message = "Authenticating with Quassel Core…";
      case "session-established" -> message = "Quassel session established; waiting for sync…";
      case "sync-ready" -> {
        message = "Quassel sync complete; connection ready.";
        state.clearSetupPending(sid);
      }
      case "setup-required" -> {
        String reason = detail.isEmpty() ? "Quassel Core setup is required before login." : detail;
        connections.setupRequired(sid, reason);
        state.markSetupPending(sid);
        message = "Quassel Core setup is required before this connection can log in.";
        boolean suppressPrompt = promptSuppressedServers.remove(sid);
        if (suppressPrompt) {
          ui.appendStatus(
              status,
              "(qsetup)",
              "Quassel setup required. Run /quasselsetup "
                  + sid
                  + " or use Run/Complete Quassel Setup... from the server menu.");
        } else {
          String notice =
              "Quassel setup required for server '"
                  + sid
                  + "'. Opening setup dialog now. If you close it, run /quasselsetup "
                  + sid
                  + " or use Run/Complete Quassel Setup... from the server menu.";
          ui.enqueueStatusNotice(notice, status);
          prompt = true;
        }
      }
      default -> {
        return false;
      }
    }

    if (!message.isEmpty()) {
      ui.appendStatusAt(status, event.at(), "(conn)", message);
      if (activeTarget != null
          && Objects.equals(activeTarget.serverId(), sid)
          && !activeTarget.isStatus()) {
        ui.appendStatusAt(activeTarget, event.at(), "(conn)", message);
      }
    }
    if (prompt) {
      promptIfSetupPending(sid, status);
    }
    if ("sync-ready".equals(phase)) {
      showNetworks(sid);
      openNetworkManagerIfQueued(sid, status);
    }
    return true;
  }

  private void promptIfSetupPending(String sid, TargetRef status) {
    if (!quasselControl.isQuasselCoreSetupPending(sid)) return;

    QuasselCoreSetupPrompt prompt =
        quasselControl
            .quasselCoreSetupPrompt(sid)
            .orElse(new QuasselCoreSetupPrompt(sid, "", List.of(), List.of(), Map.of()));
    Optional<QuasselCoreSetupRequest> maybeRequest = ui.promptQuasselCoreSetup(sid, prompt);
    if (maybeRequest == null || maybeRequest.isEmpty()) {
      return;
    }
    QuasselCoreSetupRequest request = maybeRequest.orElseThrow();

    disposables.add(
        quasselControl
            .submitQuasselCoreSetup(sid, request)
            .subscribe(
                () -> {
                  syncQuasselSetupCredentials(sid, request);
                  state.markSetupSubmitted(sid);
                  ui.appendStatus(
                      status, "(qsetup)", "Quassel Core setup submitted. Reconnecting…");
                  connections.connect(sid);
                },
                err -> ui.appendError(status, "(qsetup-error)", String.valueOf(err))));
  }

  private void showNetworks(String sid) {
    disposables.add(
        Single.fromCallable(() -> readNetworks(sid))
            .subscribeOn(RxVirtualSchedulers.io())
            .observeOn(AppSchedulers.edt())
            .subscribe(
                safeNetworks -> ui.syncQuasselNetworks(sid, safeNetworks),
                err ->
                    log.debug(
                        "Unable to refresh Quassel network snapshot on sync-ready: serverId={}",
                        sid,
                        err)));
  }

  private void openNetworkManagerIfQueued(String sid, TargetRef status) {
    boolean queuedFromSetup = state.consumeOpenNetworkManagerOnSyncReady(sid);
    boolean queuedFromManager = networkManagerQueuedServers.remove(sid);
    if (!queuedFromSetup && !queuedFromManager) return;

    if (queuedFromManager) {
      ui.appendStatus(status, "(qnet-ui)", "Connected. Opening Quassel Network Manager…");
      ui.openQuasselNetworkManager(sid);
      return;
    }

    disposables.add(
        Single.fromCallable(() -> readNetworks(sid))
            .subscribeOn(RxVirtualSchedulers.io())
            .observeOn(AppSchedulers.edt())
            .subscribe(
                networks -> {
                  if (networks.isEmpty()) {
                    ui.appendStatus(
                        status,
                        "(qsetup)",
                        "Quassel setup complete. Opening Quassel Network Manager to add your first network…");
                  } else {
                    ui.appendStatus(
                        status,
                        "(qsetup)",
                        "Quassel setup complete. Opening Quassel Network Manager…");
                  }
                  ui.openQuasselNetworkManager(sid);
                },
                err -> {
                  log.debug(
                      "Unable to read Quassel network snapshot before opening manager: serverId={}",
                      sid,
                      err);
                  ui.appendStatus(
                      status,
                      "(qsetup)",
                      "Quassel setup complete. Opening Quassel Network Manager…");
                  ui.openQuasselNetworkManager(sid);
                }));
  }

  private List<QuasselCoreNetworkSummary> readNetworks(String sid) {
    List<QuasselCoreNetworkSummary> networks = quasselControl.quasselCoreNetworks(sid);
    return networks == null ? List.of() : List.copyOf(networks);
  }
}

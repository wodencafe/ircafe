package cafe.woden.ircclient.app.core;

import cafe.woden.ircclient.app.AppSchedulers;
import cafe.woden.ircclient.app.api.Ircv3CapabilityToggleRequest;
import cafe.woden.ircclient.app.api.MediatorControlPort;
import cafe.woden.ircclient.app.api.UiEventPort;
import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.app.api.UserActionRequest;
import cafe.woden.ircclient.app.commands.ParsedInput;
import cafe.woden.ircclient.config.api.ServerRegistryPort;
import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.irc.ServerIrcEvent;
import cafe.woden.ircclient.irc.port.IrcMediatorInteractionPort;
import cafe.woden.ircclient.model.TargetRef;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.core.Scheduler;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import io.reactivex.rxjava3.schedulers.Schedulers;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Predicate;
import org.jmolecules.architecture.hexagonal.Application;
import org.jmolecules.architecture.layered.ApplicationLayer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/** App mediator. */
@Component
@Lazy
@Application
@ApplicationLayer
public class IrcMediator implements MediatorControlPort {

  private static final Scheduler IRC_EVENT_PREPARE_SCHEDULER = Schedulers.computation();

  @Qualifier("ircMediatorInteractionPort")
  private final IrcMediatorInteractionPort irc;

  private final UiEventPort uiEvents;
  private final UiPort ui;
  private final ServerRegistryPort serverRegistry;
  private final ConnectionCoordinator connectionCoordinator;
  private final MediatorConnectivityLifecycleOrchestrator mediatorConnectivityLifecycleOrchestrator;
  private final MediatorServerStatusEventHandler mediatorServerStatusEventHandler;
  private final MediatorInviteEventHandler mediatorInviteEventHandler;
  private final MediatorChannelMembershipEventHandler mediatorChannelMembershipEventHandler;
  private final MediatorRosterStatusEventHandler mediatorRosterStatusEventHandler;
  private final MediatorIrcv3PresenceEventHandler mediatorIrcv3PresenceEventHandler;
  private final MediatorIrcv3EventHandler mediatorIrcv3EventHandler;
  private final MediatorChannelStateEventHandler mediatorChannelStateEventHandler;
  private final MediatorOutboundUiActionHandler mediatorOutboundUiActionHandler;
  private final MediatorConnectionSubscriptionBinder mediatorConnectionSubscriptionBinder;
  private final MediatorUiSubscriptionBinder mediatorUiSubscriptionBinder;

  private final TargetCoordinator targetCoordinator;

  private final MediatorInboundEventPreparationService eventPreparationService;
  private final MediatorInboundTextEventHandler mediatorInboundTextEventHandler;
  private final MediatorCtcpRequestEventHandler mediatorCtcpRequestEventHandler;

  private final CompositeDisposable disposables = new CompositeDisposable();

  private final java.util.concurrent.atomic.AtomicBoolean started =
      new java.util.concurrent.atomic.AtomicBoolean(false);

  public record InboundMessageDedupDiagnostics(
      String serverId,
      String target,
      String eventType,
      long suppressedCount,
      long suppressedTotal,
      String messageIdSample) {}

  public IrcMediator(
      @Qualifier("ircMediatorInteractionPort") IrcMediatorInteractionPort irc,
      UiEventPort uiEvents,
      UiPort ui,
      ServerRegistryPort serverRegistry,
      ConnectionCoordinator connectionCoordinator,
      MediatorConnectivityLifecycleOrchestrator mediatorConnectivityLifecycleOrchestrator,
      MediatorServerStatusEventHandler mediatorServerStatusEventHandler,
      MediatorInviteEventHandler mediatorInviteEventHandler,
      MediatorChannelMembershipEventHandler mediatorChannelMembershipEventHandler,
      MediatorRosterStatusEventHandler mediatorRosterStatusEventHandler,
      MediatorIrcv3PresenceEventHandler mediatorIrcv3PresenceEventHandler,
      MediatorIrcv3EventHandler mediatorIrcv3EventHandler,
      MediatorChannelStateEventHandler mediatorChannelStateEventHandler,
      MediatorOutboundUiActionHandler mediatorOutboundUiActionHandler,
      MediatorConnectionSubscriptionBinder mediatorConnectionSubscriptionBinder,
      MediatorUiSubscriptionBinder mediatorUiSubscriptionBinder,
      TargetCoordinator targetCoordinator,
      MediatorInboundEventPreparationService eventPreparationService,
      MediatorInboundTextEventHandler mediatorInboundTextEventHandler,
      MediatorCtcpRequestEventHandler mediatorCtcpRequestEventHandler) {
    this.irc = irc;
    this.uiEvents = uiEvents;
    this.ui = ui;
    this.serverRegistry = serverRegistry;
    this.connectionCoordinator = connectionCoordinator;
    this.mediatorConnectivityLifecycleOrchestrator = mediatorConnectivityLifecycleOrchestrator;
    this.mediatorServerStatusEventHandler = mediatorServerStatusEventHandler;
    this.mediatorInviteEventHandler = mediatorInviteEventHandler;
    this.mediatorChannelMembershipEventHandler = mediatorChannelMembershipEventHandler;
    this.mediatorRosterStatusEventHandler = mediatorRosterStatusEventHandler;
    this.mediatorIrcv3PresenceEventHandler = mediatorIrcv3PresenceEventHandler;
    this.mediatorIrcv3EventHandler = mediatorIrcv3EventHandler;
    this.mediatorChannelStateEventHandler = mediatorChannelStateEventHandler;
    this.mediatorOutboundUiActionHandler = mediatorOutboundUiActionHandler;
    this.mediatorConnectionSubscriptionBinder = mediatorConnectionSubscriptionBinder;
    this.mediatorUiSubscriptionBinder = mediatorUiSubscriptionBinder;
    this.targetCoordinator = targetCoordinator;
    this.eventPreparationService = eventPreparationService;
    this.mediatorInboundTextEventHandler = mediatorInboundTextEventHandler;
    this.mediatorCtcpRequestEventHandler = mediatorCtcpRequestEventHandler;
  }

  @PostConstruct
  void init() {
    start();
  }

  @PreDestroy
  void shutdown() {
    stop();
  }

  public void start() {
    if (!started.compareAndSet(false, true)) {
      return;
    }

    mediatorUiSubscriptionBinder.bind(
        uiEvents,
        ui,
        targetCoordinator,
        disposables,
        this::handleUserActionRequest,
        this::handleOutgoingLine,
        this::handleBackendNamedCommandRequest);
    bindIrcEventSubscriptions();
    bindLabeledResponseTimeoutTicker();
    bindIrcv3CapabilityToggleSubscriptions();
    mediatorConnectionSubscriptionBinder.bind(
        uiEvents, ui, connectionCoordinator, targetCoordinator, serverRegistry, disposables);
  }

  private void bindIrcEventSubscriptions() {
    disposables.add(
        offloadSelectedEventProcessing(
                irc.events(),
                eventPreparationService::shouldPrepareOffEdt,
                eventPreparationService::prepare,
                IRC_EVENT_PREPARE_SCHEDULER,
                AppSchedulers.edt())
            .subscribe(
                this::onServerIrcEvent,
                err ->
                    ui.appendError(
                        targetCoordinator.safeStatusTarget(), "(irc-error)", err.toString())));
  }

  static <T, R> Flowable<R> offloadSelectedEventProcessing(
      Flowable<T> events,
      Predicate<T> shouldOffload,
      Function<T, R> mapper,
      Scheduler offloadScheduler,
      Scheduler observeScheduler) {
    Objects.requireNonNull(events, "events");
    Objects.requireNonNull(shouldOffload, "shouldOffload");
    Objects.requireNonNull(mapper, "mapper");
    Objects.requireNonNull(offloadScheduler, "offloadScheduler");
    Objects.requireNonNull(observeScheduler, "observeScheduler");
    return events
        .concatMap(
            event ->
                shouldOffload.test(event)
                    ? Single.fromCallable(
                            () -> Objects.requireNonNull(mapper.apply(event), "mapped"))
                        .subscribeOn(offloadScheduler)
                        .toFlowable()
                    : Flowable.fromCallable(
                        () -> Objects.requireNonNull(mapper.apply(event), "mapped")))
        .observeOn(observeScheduler);
  }

  private void bindLabeledResponseTimeoutTicker() {
    disposables.add(
        timeoutMaintenanceTicks(Schedulers.computation(), AppSchedulers.edt())
            .subscribe(
                tick -> {
                  mediatorServerStatusEventHandler.handleLabeledRequestTimeouts();
                  mediatorServerStatusEventHandler.handlePendingEchoTimeouts();
                },
                err ->
                    ui.appendError(
                        targetCoordinator.safeStatusTarget(),
                        "(label-timeout)",
                        String.valueOf(err))));
  }

  static Flowable<Long> timeoutMaintenanceTicks(
      Scheduler intervalScheduler, Scheduler observeScheduler) {
    Objects.requireNonNull(intervalScheduler, "intervalScheduler");
    Objects.requireNonNull(observeScheduler, "observeScheduler");
    return Flowable.interval(5, 5, TimeUnit.SECONDS, intervalScheduler)
        .onBackpressureLatest()
        .observeOn(observeScheduler);
  }

  private void bindIrcv3CapabilityToggleSubscriptions() {
    disposables.add(
        uiEvents
            .ircv3CapabilityToggleRequests()
            .observeOn(AppSchedulers.edt())
            .subscribe(
                this::handleIrcv3CapabilityToggleRequest,
                err ->
                    ui.appendError(
                        targetCoordinator.safeStatusTarget(), "(ui-error)", String.valueOf(err))));
  }

  private void handleUserActionRequest(UserActionRequest req) {
    mediatorOutboundUiActionHandler.handleUserActionRequest(disposables, req);
  }

  private void handleIrcv3CapabilityToggleRequest(Ircv3CapabilityToggleRequest req) {
    mediatorOutboundUiActionHandler.handleIrcv3CapabilityToggleRequest(disposables, req);
  }

  public void stop() {
    if (!started.compareAndSet(true, false)) {
      return;
    }
    disposables.dispose();
  }

  @Override
  public void connectAll() {
    connectionCoordinator.connectAll();
  }

  @Override
  public void connectAutoConnectOnStartServers() {
    connectionCoordinator.connectAutoConnectOnStartServers();
  }

  public void disconnectAll() {
    connectionCoordinator.disconnectAll();
  }

  private void handleOutgoingLine(String raw) {
    mediatorOutboundUiActionHandler.handleOutgoingLine(disposables, raw);
  }

  private void handleBackendNamedCommandRequest(ParsedInput.BackendNamed command) {
    mediatorOutboundUiActionHandler.handleBackendNamedCommandRequest(disposables, command);
  }

  private void onServerIrcEvent(ServerIrcEvent se) {
    onServerIrcEvent(eventPreparationService.prepare(se));
  }

  private void onServerIrcEvent(PreparedServerIrcEvent prepared) {
    if (prepared == null) return;
    ServerIrcEvent se = prepared.event();
    if (se == null) return;

    String sid = se.serverId();
    IrcEvent e = se.event();

    TargetRef status = new TargetRef(sid, "status");
    if (mediatorConnectivityLifecycleOrchestrator.isConnectivityLifecycleEvent(e)) {
      mediatorConnectivityLifecycleOrchestrator.handleConnectivityLifecycleEvent(sid, e);
      return;
    }

    switch (e) {
      case IrcEvent.NickChanged ev -> {
        mediatorServerStatusEventHandler.handleNickChanged(sid, status, ev);
      }
      case IrcEvent.ChannelMessage ev -> {
        mediatorInboundTextEventHandler.handleChannelMessage(sid, prepared, ev);
      }
      case IrcEvent.ChannelAction ev -> {
        mediatorInboundTextEventHandler.handleChannelAction(sid, prepared, ev);
      }
      case IrcEvent.ChannelModeObserved ev -> {
        handleChannelModeObserved(sid, ev);
      }

      case IrcEvent.ChannelTopicUpdated ev -> {
        handleChannelTopicUpdated(sid, ev);
      }

      case IrcEvent.PrivateMessage ev -> {
        mediatorInboundTextEventHandler.handlePrivateMessage(sid, prepared, ev);
      }

      case IrcEvent.PrivateAction ev -> {
        mediatorInboundTextEventHandler.handlePrivateAction(sid, prepared, ev);
      }
      case IrcEvent.Notice ev -> {
        mediatorInboundTextEventHandler.handleNotice(sid, status, prepared, ev);
      }
      case IrcEvent.WallopsReceived ev -> {
        mediatorServerStatusEventHandler.handleWallopsReceived(sid, status, ev);
      }
      case IrcEvent.ServerTimeNotNegotiated ev -> {
        mediatorServerStatusEventHandler.handleServerTimeNotNegotiated(sid, status, ev);
      }
      case IrcEvent.StandardReply ev -> {
        mediatorServerStatusEventHandler.handleStandardReplyEvent(sid, status, ev);
      }
      case IrcEvent.ChannelListStarted ev -> {
        mediatorServerStatusEventHandler.handleChannelListStarted(sid, ev);
      }
      case IrcEvent.ChannelListEntry ev -> {
        mediatorServerStatusEventHandler.handleChannelListEntry(sid, ev);
      }
      case IrcEvent.ChannelListEnded ev -> {
        mediatorServerStatusEventHandler.handleChannelListEnded(sid, ev);
      }
      case IrcEvent.ChannelBanListStarted ev -> {
        mediatorServerStatusEventHandler.handleChannelBanListStarted(sid, ev);
      }
      case IrcEvent.ChannelBanListEntry ev -> {
        mediatorServerStatusEventHandler.handleChannelBanListEntry(sid, ev);
      }
      case IrcEvent.ChannelBanListEnded ev -> {
        mediatorServerStatusEventHandler.handleChannelBanListEnded(sid, ev);
      }
      case cafe.woden.ircclient.irc.IrcEvent.ServerResponseLine ev -> {
        mediatorServerStatusEventHandler.handleServerResponseLineEvent(sid, status, ev);
      }
      case IrcEvent.ChatHistoryBatchReceived ev -> {
        handleChatHistoryBatchReceived(sid, ev);
      }

      case IrcEvent.ZncPlaybackBatchReceived ev -> {
        handleZncPlaybackBatchReceived(sid, ev);
      }
      case IrcEvent.CtcpRequestReceived ev -> {
        mediatorCtcpRequestEventHandler.handleCtcpRequest(sid, status, prepared, ev);
      }
      case IrcEvent.AwayStatusChanged ev -> {
        mediatorServerStatusEventHandler.handleAwayStatusChanged(sid, status, ev);
      }
      case IrcEvent.WhoisResult ev -> {
        mediatorServerStatusEventHandler.handleWhoisResult(sid, status, ev);
      }

      case IrcEvent.InvitedToChannel ev -> {
        mediatorInviteEventHandler.handleInvitedToChannel(disposables, sid, status, ev);
      }

      case IrcEvent.UserJoinedChannel ev -> {
        mediatorChannelMembershipEventHandler.handleUserJoinedChannel(sid, ev);
      }

      case IrcEvent.UserPartedChannel ev -> {
        mediatorChannelMembershipEventHandler.handleUserPartedChannel(sid, ev);
      }

      case IrcEvent.LeftChannel ev -> {
        mediatorChannelMembershipEventHandler.handleLeftChannel(sid, ev);
      }

      case IrcEvent.UserKickedFromChannel ev -> {
        mediatorChannelMembershipEventHandler.handleUserKickedFromChannel(sid, ev);
      }

      case IrcEvent.KickedFromChannel ev -> {
        mediatorChannelMembershipEventHandler.handleKickedFromChannel(sid, ev);
      }

      case IrcEvent.UserQuitChannel ev -> {
        mediatorChannelMembershipEventHandler.handleUserQuitChannel(sid, ev);
      }

      case IrcEvent.UserNickChangedChannel ev -> {
        mediatorChannelMembershipEventHandler.handleUserNickChangedChannel(sid, ev);
      }

      case IrcEvent.ChannelRedirected ev -> {
        mediatorChannelMembershipEventHandler.handleChannelRedirected(sid, ev);
      }

      case IrcEvent.JoinedChannel ev -> {
        mediatorChannelMembershipEventHandler.handleJoinedChannel(sid, ev);
      }

      case IrcEvent.JoinFailed ev -> {
        mediatorChannelMembershipEventHandler.handleJoinFailed(sid, status, ev);
      }

      case IrcEvent.NickListUpdated ev -> {
        handleNickListUpdated(sid, ev, prepared.rosterPrepared());
      }

      case IrcEvent.UserHostmaskObserved ev -> {
        handleUserHostmaskObserved(sid, ev);
      }

      case IrcEvent.UserHostChanged ev -> {
        mediatorRosterStatusEventHandler.handleUserHostChanged(sid, status, ev);
      }

      case IrcEvent.UserAwayStateObserved ev -> {
        mediatorRosterStatusEventHandler.handleUserAwayStateObserved(sid, ev);
      }

      case IrcEvent.UserAccountStateObserved ev -> {
        mediatorRosterStatusEventHandler.handleUserAccountStateObserved(sid, ev);
      }

      case IrcEvent.MonitorOnlineObserved ev -> {
        mediatorRosterStatusEventHandler.handleMonitorOnlineObserved(sid, ev);
      }

      case IrcEvent.MonitorOfflineObserved ev -> {
        mediatorRosterStatusEventHandler.handleMonitorOfflineObserved(sid, ev);
      }

      case IrcEvent.MonitorListObserved ev -> {
        mediatorRosterStatusEventHandler.handleMonitorListObserved(sid, ev);
      }

      case IrcEvent.MonitorListEnded ev -> {
        mediatorRosterStatusEventHandler.handleMonitorListEnded(sid, ev);
      }

      case IrcEvent.MonitorListFull ev -> {
        mediatorRosterStatusEventHandler.handleMonitorListFull(sid, ev);
      }

      case IrcEvent.UserSetNameObserved ev -> {
        mediatorRosterStatusEventHandler.handleUserSetNameObserved(sid, status, ev);
      }

      case IrcEvent.UserTypingObserved ev -> {
        mediatorIrcv3PresenceEventHandler.handleUserTypingObserved(sid, status, ev);
      }

      case IrcEvent.ReadMarkerObserved ev -> {
        mediatorIrcv3PresenceEventHandler.handleReadMarkerObserved(sid, status, ev);
      }

      case IrcEvent.MessageReplyObserved ev -> {
        // Reply context is rendered inline from IRCv3 tags on the message line itself.
      }

      case IrcEvent.MessageReactObserved ev -> {
        mediatorIrcv3EventHandler.handleMessageReactObserved(sid, status, ev);
      }

      case IrcEvent.MessageUnreactObserved ev -> {
        mediatorIrcv3EventHandler.handleMessageUnreactObserved(sid, status, ev);
      }

      case IrcEvent.MessageRedactionObserved ev -> {
        mediatorIrcv3EventHandler.handleMessageRedactionObserved(sid, status, ev);
      }

      case IrcEvent.LabeledResponseObserved ev -> {
        mediatorServerStatusEventHandler.handleLabeledResponseObserved(sid, status, ev);
      }

      case IrcEvent.Ircv3CapabilityChanged ev -> {
        mediatorIrcv3EventHandler.handleIrcv3CapabilityChanged(sid, status, ev);
      }

      case IrcEvent.Error ev -> {
        mediatorServerStatusEventHandler.handleError(sid, status, ev);
      }

      default -> {}
    }
  }

  private void handleChannelModeObserved(String sid, IrcEvent.ChannelModeObserved ev) {
    mediatorChannelStateEventHandler.handleChannelModeObserved(sid, ev);
  }

  private void handleChannelTopicUpdated(String sid, IrcEvent.ChannelTopicUpdated ev) {
    mediatorChannelStateEventHandler.handleChannelTopicUpdated(sid, ev);
  }

  private void handleChatHistoryBatchReceived(String sid, IrcEvent.ChatHistoryBatchReceived ev) {
    mediatorChannelStateEventHandler.handleChatHistoryBatchReceived(sid, ev);
  }

  private void handleZncPlaybackBatchReceived(String sid, IrcEvent.ZncPlaybackBatchReceived ev) {
    mediatorChannelStateEventHandler.handleZncPlaybackBatchReceived(sid, ev);
  }

  private void handleNickListUpdated(
      String sid, IrcEvent.NickListUpdated ev, boolean rosterPrepared) {
    mediatorChannelStateEventHandler.handleNickListUpdated(sid, ev, rosterPrepared);
  }

  private void handleUserHostmaskObserved(String sid, IrcEvent.UserHostmaskObserved ev) {
    mediatorChannelStateEventHandler.handleUserHostmaskObserved(sid, ev);
  }
}

package cafe.woden.ircclient.app;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.same;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.InterceptorEventType;
import cafe.woden.ircclient.app.api.IrcEventNotifierPort;
import cafe.woden.ircclient.app.api.Ircv3ReadMarkerFeatureSupport;
import cafe.woden.ircclient.app.api.MonitorFallbackPort;
import cafe.woden.ircclient.app.api.NotificationRuleMatch;
import cafe.woden.ircclient.app.api.NotificationRuleMatcherPort;
import cafe.woden.ircclient.app.api.TrayNotificationsPort;
import cafe.woden.ircclient.app.api.UiEventPort;
import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.app.api.UiSettingsPort;
import cafe.woden.ircclient.app.api.UiSettingsSnapshot;
import cafe.woden.ircclient.app.api.UiSettingsSnapshotTestFixtures;
import cafe.woden.ircclient.app.commands.CommandParser;
import cafe.woden.ircclient.app.commands.ParsedInput;
import cafe.woden.ircclient.app.commands.UserCommandAliasEngine;
import cafe.woden.ircclient.app.commands.spi.BuiltInBackendNamedCommandNames;
import cafe.woden.ircclient.app.core.ConnectionCoordinator;
import cafe.woden.ircclient.app.core.InboundMessageDeduplicator;
import cafe.woden.ircclient.app.core.IrcMediator;
import cafe.woden.ircclient.app.core.MediatorAlertNotificationHandler;
import cafe.woden.ircclient.app.core.MediatorChannelMembershipEventHandler;
import cafe.woden.ircclient.app.core.MediatorChannelStateEventHandler;
import cafe.woden.ircclient.app.core.MediatorConnectionSubscriptionBinder;
import cafe.woden.ircclient.app.core.MediatorConnectivityLifecycleOrchestrator;
import cafe.woden.ircclient.app.core.MediatorCtcpRequestEventHandler;
import cafe.woden.ircclient.app.core.MediatorHistoryIngestOrchestrator;
import cafe.woden.ircclient.app.core.MediatorInboundEventPreparationService;
import cafe.woden.ircclient.app.core.MediatorInboundTextAlerts;
import cafe.woden.ircclient.app.core.MediatorInboundTextEventHandler;
import cafe.woden.ircclient.app.core.MediatorInviteEventHandler;
import cafe.woden.ircclient.app.core.MediatorIrcv3EventHandler;
import cafe.woden.ircclient.app.core.MediatorIrcv3PresenceEventHandler;
import cafe.woden.ircclient.app.core.MediatorMemoServObserver;
import cafe.woden.ircclient.app.core.MediatorNoticeRenderer;
import cafe.woden.ircclient.app.core.MediatorNotificationSupport;
import cafe.woden.ircclient.app.core.MediatorOutboundUiActionHandler;
import cafe.woden.ircclient.app.core.MediatorPendingEchoFailureHandler;
import cafe.woden.ircclient.app.core.MediatorPendingEchoResolver;
import cafe.woden.ircclient.app.core.MediatorRosterStatusEventHandler;
import cafe.woden.ircclient.app.core.MediatorServerStatusEventHandler;
import cafe.woden.ircclient.app.core.MediatorTargetUiSupport;
import cafe.woden.ircclient.app.core.MediatorUiSubscriptionBinder;
import cafe.woden.ircclient.app.core.TargetCoordinator;
import cafe.woden.ircclient.app.core.mode.InboundModeEventHandler;
import cafe.woden.ircclient.app.outbound.OutboundCommandDispatcher;
import cafe.woden.ircclient.app.outbound.backend.OutboundBackendCapabilityPolicy;
import cafe.woden.ircclient.app.outbound.dcc.OutboundDccCommandService;
import cafe.woden.ircclient.app.translation.MessageTranslationDispatcher;
import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.config.IrcPropertiesTestFixtures;
import cafe.woden.ircclient.config.adapter.RuntimeConfigServerTreeAdapter;
import cafe.woden.ircclient.config.runtime.RuntimeConfigStore;
import cafe.woden.ircclient.config.servers.ServerRegistry;
import cafe.woden.ircclient.ignore.api.InboundIgnorePolicyPort;
import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.irc.ServerIrcEvent;
import cafe.woden.ircclient.irc.enrichment.UserInfoEnrichmentService;
import cafe.woden.ircclient.irc.ircv3.Ircv3RuntimeTestFixtures;
import cafe.woden.ircclient.irc.port.IrcMediatorInteractionPort;
import cafe.woden.ircclient.irc.port.IrcNegotiatedFeaturePort;
import cafe.woden.ircclient.irc.port.IrcReadMarkerPort;
import cafe.woden.ircclient.irc.port.IrcTypingPort;
import cafe.woden.ircclient.irc.roster.UserListStore;
import cafe.woden.ircclient.model.IrcEventNotificationRule;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.state.api.AwayRoutingPort;
import cafe.woden.ircclient.state.api.ChatHistoryRequestRoutingPort;
import cafe.woden.ircclient.state.api.CtcpRoutingPort;
import cafe.woden.ircclient.state.api.JoinRoutingPort;
import cafe.woden.ircclient.state.api.LabeledResponseRoutingPort;
import cafe.woden.ircclient.state.api.ModeRoutingPort;
import cafe.woden.ircclient.state.api.PendingEchoMessagePort;
import cafe.woden.ircclient.state.api.PendingInvitePort;
import cafe.woden.ircclient.state.api.ServerIsupportStatePort;
import cafe.woden.ircclient.state.api.WhoisRoutingPort;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import java.lang.reflect.Method;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.context.ApplicationEventPublisher;

class IrcMediatorMockVerifyTest {

  private final Ircv3RuntimeTestFixtures.Runtime ircv3Runtime = Ircv3RuntimeTestFixtures.runtime();
  private final IrcMediatorInteractionPort irc = mock(IrcMediatorInteractionPort.class);
  private final IrcTypingPort typingPort = mock(IrcTypingPort.class);
  private final IrcReadMarkerPort readMarkerPort = mock(IrcReadMarkerPort.class);
  private final IrcNegotiatedFeaturePort negotiatedFeaturePort =
      mock(IrcNegotiatedFeaturePort.class);
  private final UiEventPort uiEvents = mock(UiEventPort.class);
  private final UiPort ui = mock(UiPort.class);
  private final CommandParser commandParser = mock(CommandParser.class);
  private final UserCommandAliasEngine userCommandAliasEngine = mock(UserCommandAliasEngine.class);
  private final ServerRegistry serverRegistry = mock(ServerRegistry.class);
  private final RuntimeConfigStore runtimeConfig = mock(RuntimeConfigStore.class);
  private final ConnectionCoordinator connectionCoordinator = mock(ConnectionCoordinator.class);
  private final OutboundBackendCapabilityPolicy outboundBackendCapabilityPolicy =
      mock(OutboundBackendCapabilityPolicy.class);
  private final MediatorConnectionSubscriptionBinder mediatorConnectionSubscriptionBinder =
      mock(MediatorConnectionSubscriptionBinder.class);
  private final MediatorUiSubscriptionBinder mediatorUiSubscriptionBinder =
      mock(MediatorUiSubscriptionBinder.class);
  private final MediatorHistoryIngestOrchestrator mediatorHistoryIngestOrchestrator =
      mock(MediatorHistoryIngestOrchestrator.class);
  private final OutboundCommandDispatcher outboundCommandDispatcher =
      mock(OutboundCommandDispatcher.class);
  private final OutboundDccCommandService outboundDccCommandService =
      mock(OutboundDccCommandService.class);
  private final TargetCoordinator targetCoordinator = mock(TargetCoordinator.class);
  private final UiSettingsPort uiSettingsPort = mock(UiSettingsPort.class);
  private final cafe.woden.ircclient.config.api.Ircv3CapabilityNameResolverPort
      ircv3CapabilityNameResolver =
          new cafe.woden.ircclient.config.api.Ircv3CapabilityNameResolverPort() {};
  private final TrayNotificationsPort trayNotificationsPort = mock(TrayNotificationsPort.class);
  private final NotificationRuleMatcherPort notificationRuleMatcherPort =
      mock(NotificationRuleMatcherPort.class);
  private final UserInfoEnrichmentService userInfoEnrichmentService =
      mock(UserInfoEnrichmentService.class);
  private final UserListStore userListStore = mock(UserListStore.class);
  private final WhoisRoutingPort whoisRoutingState = mock(WhoisRoutingPort.class);
  private final CtcpRoutingPort ctcpRoutingState = mock(CtcpRoutingPort.class);
  private final ModeRoutingPort modeRoutingState = mock(ModeRoutingPort.class);
  private final AwayRoutingPort awayRoutingState = mock(AwayRoutingPort.class);
  private final ChatHistoryRequestRoutingPort chatHistoryRequestRoutingState =
      mock(ChatHistoryRequestRoutingPort.class);
  private final JoinRoutingPort joinRoutingState = mock(JoinRoutingPort.class);
  private final LabeledResponseRoutingPort labeledResponseRoutingState =
      mock(LabeledResponseRoutingPort.class);
  private final PendingEchoMessagePort pendingEchoMessageState = mock(PendingEchoMessagePort.class);
  private final PendingInvitePort pendingInviteState = mock(PendingInvitePort.class);
  private final ServerIsupportStatePort serverIsupportState = mock(ServerIsupportStatePort.class);
  private final InboundModeEventHandler inboundModeEventHandler =
      mock(InboundModeEventHandler.class);
  private final IrcEventNotifierPort ircEventNotifierPort = mock(IrcEventNotifierPort.class);
  private final cafe.woden.ircclient.app.api.InterceptorIngestPort interceptorIngestPort =
      mock(cafe.woden.ircclient.app.api.InterceptorIngestPort.class);
  private final InboundIgnorePolicyPort inboundIgnorePolicy = mock(InboundIgnorePolicyPort.class);
  private final ApplicationEventPublisher applicationEventPublisher =
      mock(ApplicationEventPublisher.class);
  private final MessageTranslationDispatcher messageTranslationDispatcher =
      mock(MessageTranslationDispatcher.class);
  private final MediatorInboundEventPreparationService eventPreparationService =
      new MediatorInboundEventPreparationService(
          irc, notificationRuleMatcherPort, inboundIgnorePolicy, targetCoordinator);
  private final MediatorTargetUiSupport mediatorTargetUiSupport =
      new MediatorTargetUiSupport(ui, targetCoordinator, eventPreparationService);
  private final MediatorNotificationSupport mediatorNotificationSupport =
      new MediatorNotificationSupport(
          ircEventNotifierPort,
          interceptorIngestPort,
          userListStore,
          targetCoordinator,
          mediatorTargetUiSupport);
  private final MediatorPendingEchoFailureHandler mediatorPendingEchoFailureHandler =
      new MediatorPendingEchoFailureHandler(ui, pendingEchoMessageState);
  private final MediatorAlertNotificationHandler mediatorAlertNotificationHandler =
      new MediatorAlertNotificationHandler(irc, serverIsupportState, mediatorNotificationSupport);
  private final MediatorConnectivityLifecycleOrchestrator
      mediatorConnectivityLifecycleOrchestrator =
          new MediatorConnectivityLifecycleOrchestrator(
              ui,
              connectionCoordinator,
              targetCoordinator,
              whoisRoutingState,
              ctcpRoutingState,
              modeRoutingState,
              awayRoutingState,
              chatHistoryRequestRoutingState,
              joinRoutingState,
              labeledResponseRoutingState,
              pendingInviteState,
              serverIsupportState,
              inboundModeEventHandler,
              mediatorPendingEchoFailureHandler,
              mediatorAlertNotificationHandler);
  private final MonitorFallbackPort monitorFallbackPort = mock(MonitorFallbackPort.class);
  private final MediatorServerStatusEventHandler mediatorServerStatusEventHandler =
      new MediatorServerStatusEventHandler(
          irc,
          ui,
          awayRoutingState,
          whoisRoutingState,
          monitorFallbackPort,
          labeledResponseRoutingState,
          pendingEchoMessageState,
          serverIsupportState,
          connectionCoordinator,
          Ircv3RuntimeTestFixtures.labeledResponse(),
          mediatorTargetUiSupport,
          mediatorNotificationSupport);
  private final MediatorInviteEventHandler mediatorInviteEventHandler =
      new MediatorInviteEventHandler(
          irc,
          ui,
          pendingInviteState,
          trayNotificationsPort,
          connectionCoordinator,
          ircEventNotifierPort,
          mediatorTargetUiSupport,
          mediatorNotificationSupport);
  private final MediatorChannelMembershipEventHandler mediatorChannelMembershipEventHandler =
      new MediatorChannelMembershipEventHandler(
          ui,
          connectionCoordinator,
          targetCoordinator,
          inboundModeEventHandler,
          userInfoEnrichmentService,
          joinRoutingState,
          new RuntimeConfigServerTreeAdapter(runtimeConfig),
          serverRegistry,
          null,
          mediatorTargetUiSupport,
          mediatorNotificationSupport,
          mediatorAlertNotificationHandler);
  private final MediatorRosterStatusEventHandler mediatorRosterStatusEventHandler =
      new MediatorRosterStatusEventHandler(ui, targetCoordinator, mediatorTargetUiSupport);
  private final Ircv3ReadMarkerFeatureSupport readMarkerFeatureSupport =
      new Ircv3ReadMarkerFeatureSupport(
          readMarkerPort, outboundBackendCapabilityPolicy, ircv3CapabilityNameResolver);
  private final MediatorIrcv3PresenceEventHandler mediatorIrcv3PresenceEventHandler =
      new MediatorIrcv3PresenceEventHandler(
          irc, typingPort, readMarkerFeatureSupport, ui, uiSettingsPort, mediatorTargetUiSupport);
  private final MediatorIrcv3EventHandler mediatorIrcv3EventHandler =
      new MediatorIrcv3EventHandler(ui, targetCoordinator, mediatorTargetUiSupport);
  private final MediatorChannelStateEventHandler mediatorChannelStateEventHandler =
      new MediatorChannelStateEventHandler(
          ui,
          targetCoordinator,
          inboundModeEventHandler,
          mediatorHistoryIngestOrchestrator,
          mediatorAlertNotificationHandler,
          mediatorTargetUiSupport,
          mediatorNotificationSupport);
  private final MediatorOutboundUiActionHandler mediatorOutboundUiActionHandler =
      new MediatorOutboundUiActionHandler(
          irc,
          ui,
          commandParser,
          userCommandAliasEngine,
          new RuntimeConfigServerTreeAdapter(runtimeConfig),
          connectionCoordinator,
          outboundCommandDispatcher,
          targetCoordinator,
          whoisRoutingState,
          ctcpRoutingState,
          ircv3CapabilityNameResolver);
  private final MediatorInboundTextEventHandler mediatorInboundTextEventHandler =
      new MediatorInboundTextEventHandler(
          negotiatedFeaturePort,
          ircv3Runtime.messageMutation(),
          new InboundMessageDeduplicator(
              ircv3Runtime.messageId(), ircv3Runtime.messageMutation(), applicationEventPublisher),
          ui,
          targetCoordinator,
          userInfoEnrichmentService,
          new MediatorPendingEchoResolver(ui, pendingEchoMessageState, mediatorTargetUiSupport),
          outboundDccCommandService,
          new MediatorMemoServObserver(ui, targetCoordinator),
          new MediatorNoticeRenderer(
              ui,
              targetCoordinator,
              ctcpRoutingState,
              eventPreparationService,
              mediatorTargetUiSupport),
          messageTranslationDispatcher,
          mediatorTargetUiSupport,
          new MediatorInboundTextAlerts(
              ui,
              trayNotificationsPort,
              ircEventNotifierPort,
              mediatorTargetUiSupport,
              mediatorNotificationSupport));

  private final IrcMediator mediator =
      new IrcMediator(
          irc,
          uiEvents,
          ui,
          serverRegistry,
          connectionCoordinator,
          mediatorConnectivityLifecycleOrchestrator,
          mediatorServerStatusEventHandler,
          mediatorInviteEventHandler,
          mediatorChannelMembershipEventHandler,
          mediatorRosterStatusEventHandler,
          mediatorIrcv3PresenceEventHandler,
          mediatorIrcv3EventHandler,
          mediatorChannelStateEventHandler,
          mediatorOutboundUiActionHandler,
          mediatorConnectionSubscriptionBinder,
          mediatorUiSubscriptionBinder,
          targetCoordinator,
          eventPreparationService,
          mediatorInboundTextEventHandler,
          new MediatorCtcpRequestEventHandler(
              ui,
              outboundDccCommandService,
              uiSettingsPort,
              mediatorTargetUiSupport,
              mediatorNotificationSupport));

  @Test
  void startBindsUiIrcAndConnectionCollaboratorsInOrderOnce() {
    when(irc.events()).thenReturn(Flowable.never());
    when(uiEvents.ircv3CapabilityToggleRequests()).thenReturn(Flowable.never());

    mediator.start();
    mediator.start();

    InOrder inOrder =
        inOrder(mediatorUiSubscriptionBinder, irc, uiEvents, mediatorConnectionSubscriptionBinder);
    inOrder
        .verify(mediatorUiSubscriptionBinder)
        .bind(
            eq(uiEvents),
            eq(ui),
            eq(targetCoordinator),
            any(CompositeDisposable.class),
            any(),
            any(),
            any());
    inOrder.verify(irc).events();
    inOrder.verify(uiEvents).ircv3CapabilityToggleRequests();
    inOrder
        .verify(mediatorConnectionSubscriptionBinder)
        .bind(
            eq(uiEvents),
            eq(ui),
            eq(connectionCoordinator),
            eq(targetCoordinator),
            eq(serverRegistry),
            any(CompositeDisposable.class));

    verify(mediatorUiSubscriptionBinder, times(1))
        .bind(
            eq(uiEvents),
            eq(ui),
            eq(targetCoordinator),
            any(CompositeDisposable.class),
            any(),
            any(),
            any());
    verify(mediatorConnectionSubscriptionBinder, times(1))
        .bind(
            eq(uiEvents),
            eq(ui),
            eq(connectionCoordinator),
            eq(targetCoordinator),
            eq(serverRegistry),
            any(CompositeDisposable.class));
  }

  @Test
  void outgoingLineExpansionPrintsWarningsAndDispatchesParsedLinesInOrder() throws Exception {
    TargetRef channel = new TargetRef("libera", "#ircafe");
    TargetRef status = new TargetRef("libera", "status");
    ParsedInput whois = new ParsedInput.Whois("alice");
    ParsedInput message = new ParsedInput.Msg("alice", "hi");

    when(targetCoordinator.getActiveTarget()).thenReturn(channel);
    when(userCommandAliasEngine.expand("/alias", channel))
        .thenReturn(
            new UserCommandAliasEngine.ExpansionResult(
                List.of("/whois alice", "/msg alice hi"), List.of("Alias warning")));
    when(commandParser.parse("/whois alice")).thenReturn(whois);
    when(commandParser.parse("/msg alice hi")).thenReturn(message);

    invokeHandleOutgoingLine("/alias");

    verify(ui).appendStatus(status, "(alias)", "Alias warning");

    InOrder inOrder = inOrder(commandParser, outboundCommandDispatcher);
    inOrder.verify(commandParser).parse("/whois alice");
    inOrder.verify(outboundCommandDispatcher).dispatch(any(CompositeDisposable.class), same(whois));
    inOrder.verify(commandParser).parse("/msg alice hi");
    inOrder
        .verify(outboundCommandDispatcher)
        .dispatch(any(CompositeDisposable.class), same(message));
  }

  @Test
  void quasselNetworkManagerRequestFromUiBinderOpensNetworkManager() {
    when(irc.events()).thenReturn(Flowable.never());
    when(uiEvents.ircv3CapabilityToggleRequests()).thenReturn(Flowable.never());

    mediator.start();

    @SuppressWarnings("unchecked")
    ArgumentCaptor<Consumer<ParsedInput.BackendNamed>> quasselRequestCaptor =
        ArgumentCaptor.forClass(
            (Class<Consumer<ParsedInput.BackendNamed>>) (Class<?>) Consumer.class);
    verify(mediatorUiSubscriptionBinder)
        .bind(
            eq(uiEvents),
            eq(ui),
            eq(targetCoordinator),
            any(CompositeDisposable.class),
            any(),
            any(),
            quasselRequestCaptor.capture());

    quasselRequestCaptor
        .getValue()
        .accept(
            new ParsedInput.BackendNamed(
                BuiltInBackendNamedCommandNames.QUASSEL_NETWORK_MANAGER, "quassel"));

    verify(outboundCommandDispatcher)
        .dispatch(
            any(CompositeDisposable.class),
            eq(
                new ParsedInput.BackendNamed(
                    BuiltInBackendNamedCommandNames.QUASSEL_NETWORK_MANAGER, "quassel")));
  }

  @Test
  void quasselSetupRequestFromUiBinderOpensSetupFlow() {
    when(irc.events()).thenReturn(Flowable.never());
    when(uiEvents.ircv3CapabilityToggleRequests()).thenReturn(Flowable.never());

    mediator.start();

    @SuppressWarnings("unchecked")
    ArgumentCaptor<Consumer<ParsedInput.BackendNamed>> quasselSetupRequestCaptor =
        ArgumentCaptor.forClass(
            (Class<Consumer<ParsedInput.BackendNamed>>) (Class<?>) Consumer.class);
    verify(mediatorUiSubscriptionBinder)
        .bind(
            eq(uiEvents),
            eq(ui),
            eq(targetCoordinator),
            any(CompositeDisposable.class),
            any(),
            any(),
            quasselSetupRequestCaptor.capture());

    quasselSetupRequestCaptor
        .getValue()
        .accept(
            new ParsedInput.BackendNamed(BuiltInBackendNamedCommandNames.QUASSEL_SETUP, "quassel"));

    verify(outboundCommandDispatcher)
        .dispatch(
            any(CompositeDisposable.class),
            eq(
                new ParsedInput.BackendNamed(
                    BuiltInBackendNamedCommandNames.QUASSEL_SETUP, "quassel")));
  }

  @Test
  void outgoingLineWarningsUseSafeStatusWhenNoActiveTarget() throws Exception {
    TargetRef status = new TargetRef("libera", "status");
    when(targetCoordinator.getActiveTarget()).thenReturn(null);
    when(targetCoordinator.safeStatusTarget()).thenReturn(status);
    when(userCommandAliasEngine.expand("/alias", status))
        .thenReturn(new UserCommandAliasEngine.ExpansionResult(List.of(), List.of("warn")));

    invokeHandleOutgoingLine("/alias");

    verify(ui).appendStatus(status, "(alias)", "warn");
  }

  @Test
  void mentionInActiveChannelStillRecordsHighlightNotification() throws Exception {
    TargetRef chan = new TargetRef("libera", "#ircafe");
    when(targetCoordinator.getActiveTarget()).thenReturn(chan);
    when(irc.currentNick("libera")).thenReturn(java.util.Optional.of("bob"));

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera", new IrcEvent.ChannelMessage(Instant.now(), "#ircafe", "alice", "hi bob")));

    verify(ui).recordHighlight(chan, "alice", "hi bob", "");
    verify(ui, never()).markHighlight(chan);
    verify(trayNotificationsPort).notifyHighlight("libera", "#ircafe", "alice", "hi bob");
  }

  @Test
  void mentionInBackgroundChannelMarksUnreadHighlightAndRecordsNotification() throws Exception {
    TargetRef active = new TargetRef("libera", "#other");
    TargetRef chan = new TargetRef("libera", "#ircafe");
    when(targetCoordinator.getActiveTarget()).thenReturn(active);
    when(irc.currentNick("libera")).thenReturn(java.util.Optional.of("bob"));

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera", new IrcEvent.ChannelMessage(Instant.now(), "#ircafe", "alice", "hi bob")));

    verify(ui).markHighlight(chan);
    verify(ui).recordHighlight(chan, "alice", "hi bob", "");
    verify(trayNotificationsPort).notifyHighlight("libera", "#ircafe", "alice", "hi bob");
  }

  @Test
  void channelMessageFromSenderClearsTypingIndicatorsAsDone() throws Exception {
    TargetRef chan = new TargetRef("libera", "#ircafe");

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera", new IrcEvent.ChannelMessage(Instant.now(), "#ircafe", "alice", "hello")));

    verify(ui).showTypingIndicator(chan, "alice", "done");
    verify(ui).showTypingActivity(chan, "done");
    verify(ui).showUsersTypingIndicator(chan, "alice", "done");
  }

  @Test
  void visibleInboundChannelMessageRequestsTranslationByMsgid() throws Exception {
    TargetRef chan = new TargetRef("libera", "#ircafe");
    Instant at = Instant.parse("2026-06-01T12:00:00Z");
    when(targetCoordinator.getActiveTarget()).thenReturn(chan);
    when(irc.currentNick("libera")).thenReturn(Optional.of("bob"));

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.ChannelMessage(at, "#ircafe", "alice", "hello", "msg-1", Map.of())));

    verify(messageTranslationDispatcher)
        .requestIncomingMessageTranslation(chan, at, "alice", "msg-1", "hello");
  }

  @Test
  void backgroundInboundChannelMessageDoesNotRequestTranslation() throws Exception {
    TargetRef active = new TargetRef("libera", "#other");
    TargetRef chan = new TargetRef("libera", "#ircafe");
    Instant at = Instant.parse("2026-06-01T12:00:00Z");
    when(targetCoordinator.getActiveTarget()).thenReturn(active);
    when(irc.currentNick("libera")).thenReturn(Optional.of("bob"));

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.ChannelMessage(at, "#ircafe", "alice", "hello", "msg-1", Map.of())));

    verify(ui).appendChatAt(chan, at, "alice", "hello", false, "msg-1", Map.of(), null);
    verify(messageTranslationDispatcher, never())
        .requestIncomingMessageTranslation(any(), any(), anyString(), anyString(), anyString());
  }

  @Test
  void inboundChannelMessageContinuesWhenTranslationSchedulingFails() throws Exception {
    TargetRef chan = new TargetRef("libera", "#ircafe");
    Instant at = Instant.parse("2026-06-01T12:00:00Z");
    when(targetCoordinator.getActiveTarget()).thenReturn(chan);
    when(irc.currentNick("libera")).thenReturn(Optional.of("bob"));
    when(messageTranslationDispatcher.requestIncomingMessageTranslation(
            chan, at, "alice", "msg-1", "hello"))
        .thenThrow(new IllegalStateException("translation unavailable"));

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.ChannelMessage(at, "#ircafe", "alice", "hello", "msg-1", Map.of())));

    verify(ui).appendChatAt(chan, at, "alice", "hello", false, "msg-1", Map.of(), null);
    verify(messageTranslationDispatcher)
        .requestIncomingMessageTranslation(chan, at, "alice", "msg-1", "hello");
  }

  @Test
  void matrixSelfEchoChannelMessageResolvesPendingUsingNormalizedSelfCheck() throws Exception {
    TargetRef chan = new TargetRef("matrix", "#ircafe:matrix.example.org");
    TargetRef active = new TargetRef("matrix", "#other:matrix.example.org");
    Instant at = Instant.parse("2026-03-10T16:09:00Z");
    PendingEchoMessagePort.PendingOutboundChat pending =
        new PendingEchoMessagePort.PendingOutboundChat(
            "pending-matrix-1", chan, "@alice:matrix.example.org", "hello matrix", at);

    when(targetCoordinator.getActiveTarget()).thenReturn(active);
    when(irc.currentNick("matrix")).thenReturn(Optional.of("@alice:matrix.example.org"));
    when(pendingEchoMessageState.consumeByTargetAndText(
            eq(chan), eq("@alice:matrix.example.org"), eq("hello matrix")))
        .thenReturn(Optional.of(pending));
    when(ui.resolvePendingOutgoingChat(
            eq(chan),
            eq("pending-matrix-1"),
            eq(at),
            eq("@alice:matrix.example.org"),
            eq("hello matrix"),
            eq("$m-event-1"),
            eq(Map.of("msgid", "$m-event-1"))))
        .thenReturn(true);

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "matrix",
            new IrcEvent.ChannelMessage(
                at,
                "#ircafe:matrix.example.org",
                "@alice:matrix.example.org",
                "hello matrix",
                "$m-event-1",
                Map.of("msgid", "$m-event-1"))));

    verify(pendingEchoMessageState)
        .consumeByTargetAndText(eq(chan), eq("@alice:matrix.example.org"), eq("hello matrix"));
    verify(ui)
        .resolvePendingOutgoingChat(
            eq(chan),
            eq("pending-matrix-1"),
            eq(at),
            eq("@alice:matrix.example.org"),
            eq("hello matrix"),
            eq("$m-event-1"),
            eq(Map.of("msgid", "$m-event-1")));
    verify(ui, never())
        .appendChatAt(
            eq(chan),
            any(),
            eq("@alice:matrix.example.org"),
            eq("hello matrix"),
            eq(false),
            eq("$m-event-1"),
            eq(Map.of("msgid", "$m-event-1")),
            any());
  }

  @Test
  void privateMessageFromPeerClearsTypingIndicatorAsDone() throws Exception {
    TargetRef pm = new TargetRef("libera", "alice");
    when(targetCoordinator.allowPrivateAutoOpenFromInbound(eq(pm), eq(false))).thenReturn(false);

    invokeOnServerIrcEvent(
        new ServerIrcEvent("libera", new IrcEvent.PrivateMessage(Instant.now(), "alice", "hello")));

    verify(ui).showTypingIndicator(pm, "alice", "done");
    verify(ui, never()).showTypingActivity(any(), anyString());
    verify(ui, never()).showUsersTypingIndicator(any(), anyString(), anyString());
  }

  @Test
  void memoServPrivateMessagePopulatesPanelWithoutOpeningVisibleQuery() throws Exception {
    TargetRef pm = new TargetRef("libera", "MemoServ");
    Instant at = Instant.parse("2026-06-07T12:02:00Z");
    when(targetCoordinator.allowPrivateAutoOpenFromInbound(eq(pm), eq(false))).thenReturn(true);

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera", new IrcEvent.PrivateMessage(at, "MemoServ", "1 from alice: hello")));

    verify(ui).observeMemoServNotice("libera", at, "MemoServ", "1 from alice: hello");
    verify(ui, never()).setPrivateMessageOnlineState("libera", "MemoServ", true);
    verify(ui, never()).ensureTargetExists(pm);
    verify(ui, never())
        .appendChatAt(eq(pm), any(), anyString(), anyString(), anyBoolean(), anyString(), any());
  }

  @Test
  void memoServSelfEchoDoesNotOpenVisibleQuery() throws Exception {
    TargetRef pm = new TargetRef("libera", "MemoServ");
    Instant at = Instant.parse("2026-06-07T12:03:00Z");
    when(irc.currentNick("libera")).thenReturn(Optional.of("me"));
    when(targetCoordinator.allowPrivateAutoOpenFromInbound(eq(pm), eq(true))).thenReturn(true);

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.PrivateMessage(
                at, "me", "LIST", "", Map.of("ircafe/pm-target", "MemoServ"))));

    verify(ui, never()).ensureTargetExists(pm);
    verify(ui, never()).appendChatAt(eq(pm), any(), anyString(), anyString(), anyBoolean());
    verify(ui, never())
        .appendChatAt(eq(pm), any(), anyString(), anyString(), anyBoolean(), anyString(), any());
    verify(ui, never()).observeMemoServNotice(anyString(), any(), anyString(), anyString());
  }

  @Test
  void visibleInboundPrivateMessageRequestsTranslationByTagMsgid() throws Exception {
    TargetRef pm = new TargetRef("libera", "alice");
    Instant at = Instant.parse("2026-06-01T12:01:00Z");
    when(targetCoordinator.getActiveTarget()).thenReturn(pm);
    when(irc.currentNick("libera")).thenReturn(Optional.of("me"));
    when(targetCoordinator.allowPrivateAutoOpenFromInbound(eq(pm), eq(false))).thenReturn(false);

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.PrivateMessage(
                at, "alice", "hello privately", "", Map.of("msgid", "pm-msg-1"))));

    verify(messageTranslationDispatcher)
        .requestIncomingMessageTranslation(pm, at, "alice", "pm-msg-1", "hello privately");
  }

  @Test
  void backgroundInboundPrivateMessageDoesNotRequestTranslation() throws Exception {
    TargetRef active = new TargetRef("libera", "#ircafe");
    TargetRef pm = new TargetRef("libera", "alice");
    Instant at = Instant.parse("2026-06-01T12:01:00Z");
    when(targetCoordinator.getActiveTarget()).thenReturn(active);
    when(irc.currentNick("libera")).thenReturn(Optional.of("me"));
    when(targetCoordinator.allowPrivateAutoOpenFromInbound(eq(pm), eq(false))).thenReturn(false);

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.PrivateMessage(
                at, "alice", "hello privately", "", Map.of("msgid", "pm-msg-1"))));

    verify(ui)
        .appendChatAt(pm, at, "alice", "hello privately", false, "", Map.of("msgid", "pm-msg-1"));
    verify(messageTranslationDispatcher, never())
        .requestIncomingMessageTranslation(any(), any(), anyString(), anyString(), anyString());
  }

  @Test
  void selfAuthoredPrivateMessageUsesTaggedPeerTargetAfterPreparation() throws Exception {
    TargetRef pm = new TargetRef("libera", "bob");
    when(irc.currentNick("libera")).thenReturn(Optional.of("me"));
    when(targetCoordinator.allowPrivateAutoOpenFromInbound(eq(pm), eq(true))).thenReturn(false);

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.PrivateMessage(
                Instant.now(), "me", "hello bob", "", Map.of("ircafe/pm-target", "bob"))));

    verify(ui)
        .appendChatAt(
            eq(pm),
            any(),
            eq("me"),
            eq("hello bob"),
            eq(true),
            eq(""),
            eq(Map.of("ircafe/pm-target", "bob")));
  }

  @Test
  void connectionReadyEventIsForwardedToConnectivityCoordinator() throws Exception {
    TargetRef active = new TargetRef("libera", "#ircafe");
    when(targetCoordinator.getActiveTarget()).thenReturn(active);
    IrcEvent.ConnectionReady ready = new IrcEvent.ConnectionReady(Instant.now());

    invokeOnServerIrcEvent(new ServerIrcEvent("libera", ready));

    verify(connectionCoordinator).handleConnectivityEvent("libera", ready, active);
    verify(targetCoordinator).refreshInputEnabledForActiveTarget();
  }

  @Test
  void connectionFeaturesEventIsForwardedToConnectivityCoordinator() throws Exception {
    TargetRef active = new TargetRef("quassel", "status");
    when(targetCoordinator.getActiveTarget()).thenReturn(active);
    IrcEvent.ConnectionFeaturesUpdated updated =
        new IrcEvent.ConnectionFeaturesUpdated(
            Instant.now(),
            "quassel-phase=setup-required;detail=core is not configured for client logins");

    invokeOnServerIrcEvent(new ServerIrcEvent("quassel", updated));

    verify(connectionCoordinator).handleConnectivityEvent("quassel", updated, active);
    verify(targetCoordinator).refreshInputEnabledForActiveTarget();
  }

  @Test
  void disconnectedEventClearsServerScopedMediatorState() throws Exception {
    TargetRef active = new TargetRef("libera", "#ircafe");
    Instant now = Instant.parse("2026-03-21T18:30:00Z");
    PendingEchoMessagePort.PendingOutboundChat pending =
        new PendingEchoMessagePort.PendingOutboundChat("pending-1", active, "me", "hello", now);
    IrcEvent.Disconnected disconnected = new IrcEvent.Disconnected(now, "server closed");

    when(targetCoordinator.getActiveTarget()).thenReturn(active);
    when(pendingEchoMessageState.drainServer("libera")).thenReturn(List.of(pending));

    invokeOnServerIrcEvent(new ServerIrcEvent("libera", disconnected));

    verify(connectionCoordinator).handleConnectivityEvent("libera", disconnected, active);
    verify(pendingEchoMessageState).drainServer("libera");
    verify(ui)
        .failPendingOutgoingChat(
            eq(active),
            eq("pending-1"),
            any(),
            eq("me"),
            eq("hello"),
            eq("disconnected before echo"));
    verify(ui).clearPrivateMessageOnlineStates("libera");
    verify(targetCoordinator).onServerDisconnected("libera");
    verify(whoisRoutingState).clearServer("libera");
    verify(ctcpRoutingState).clearServer("libera");
    verify(modeRoutingState).clearServer("libera");
    verify(awayRoutingState).clearServer("libera");
    verify(chatHistoryRequestRoutingState).clearServer("libera");
    verify(joinRoutingState).clearServer("libera");
    verify(labeledResponseRoutingState).clearServer("libera");
    verify(pendingInviteState).clearServer("libera");
    verify(serverIsupportState).clearServer("libera");
    verify(inboundModeEventHandler).clearServer("libera");
    verify(targetCoordinator).refreshInputEnabledForActiveTarget();
  }

  @Test
  void inviteNotifyForAnotherUserDoesNotRecordPendingInvite() throws Exception {
    Instant at = Instant.parse("2026-03-21T19:00:00Z");

    when(irc.currentNick("libera")).thenReturn(Optional.of("me"));

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera", new IrcEvent.InvitedToChannel(at, "#other", "alice", "bob", "", true)));

    verify(ui)
        .appendStatusAt(
            eq(new TargetRef("libera", "status")),
            eq(at),
            eq("(invite-notify)"),
            eq("alice invited bob to #other"));
    verify(pendingInviteState, never())
        .record(
            any(), anyString(), anyString(), anyString(), anyString(), anyString(), anyBoolean());
    verify(trayNotificationsPort, never())
        .notifyInvite(anyString(), anyString(), anyString(), anyString());
  }

  @Test
  void selfInviteRecordsPendingInviteAndShowsActions() throws Exception {
    Instant at = Instant.parse("2026-03-21T19:05:00Z");
    PendingInvitePort.PendingInvite invite =
        new PendingInvitePort.PendingInvite(
            42L, at, at, "libera", "#ircafe", "alice", "me", "because", false, 1);

    when(irc.currentNick("libera")).thenReturn(Optional.of("me"));
    when(pendingInviteState.record(at, "libera", "#ircafe", "alice", "me", "because", false))
        .thenReturn(new PendingInvitePort.RecordResult(invite, false));

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.InvitedToChannel(at, "#ircafe", "alice", "me", "because", false)));

    verify(ui)
        .appendStatusAt(
            eq(new TargetRef("libera", "status")),
            eq(at),
            eq("(invite)"),
            eq("alice invited you to #ircafe on libera (because)"));
    verify(ui)
        .appendStatus(
            eq(new TargetRef("libera", "status")),
            eq("(invite)"),
            eq(
                "Actions: /invjoin 42 | /join -i | /invignore 42 | /invwhois 42 | /invblock 42 | /invites"));
    verify(trayNotificationsPort).notifyInvite("libera", "#ircafe", "alice", "because");
    verify(irc, never()).joinChannel(anyString(), anyString());
  }

  @Test
  void kickedFromChannelAppendsErrorsAndClearsMembership() throws Exception {
    Instant at = Instant.parse("2026-03-21T19:15:00Z");

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera", new IrcEvent.KickedFromChannel(at, "#ircafe", "ops", "cleanup")));

    verify(ui)
        .appendErrorAt(
            eq(new TargetRef("libera", "#ircafe")),
            eq(at),
            eq("(kick)"),
            eq("You were kicked from #ircafe by ops (cleanup)"));
    verify(ui)
        .appendErrorAt(
            eq(new TargetRef("libera", "status")),
            eq(at),
            eq("(kick)"),
            eq("You were kicked from #ircafe by ops (cleanup)"));
    verify(inboundModeEventHandler).onLeftChannel("libera", "#ircafe");
    verify(targetCoordinator)
        .onChannelMembershipLost("libera", "#ircafe", true, "Kicked by ops (cleanup)");
  }

  @Test
  void monitorOnlineMarksPeersOnlineAndAppendsMonitorStatus() throws Exception {
    Instant at = Instant.parse("2026-03-21T19:20:00Z");
    TargetRef monitor = TargetRef.monitorGroup("libera");
    when(irc.currentNick("libera")).thenReturn(Optional.of("me"));

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera", new IrcEvent.MonitorOnlineObserved(at, List.of("alice", "bob"))));

    verify(ui).ensureTargetExists(monitor);
    verify(ui).setPrivateMessageOnlineState("libera", "alice", true);
    verify(ui).setPrivateMessageOnlineState("libera", "bob", true);
    verify(ui).appendStatusAt(monitor, at, "(monitor)", "Online: alice, bob");
  }

  @Test
  void typingObservedShowsIndicatorsWhenEnabled() throws Exception {
    Instant at = Instant.parse("2026-03-21T19:25:00Z");
    TargetRef channel = new TargetRef("libera", "#ircafe");
    when(irc.currentNick("libera")).thenReturn(Optional.of("me"));
    when(uiSettingsPort.get()).thenReturn(UiSettingsSnapshot.defaults());
    when(typingPort.isTypingAvailable("libera")).thenReturn(true);

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera", new IrcEvent.UserTypingObserved(at, "alice", "#ircafe", "active")));

    verify(ui).setPrivateMessageOnlineState("libera", "alice", true);
    verify(ui).showTypingIndicator(channel, "alice", "active");
    verify(ui).showTypingActivity(channel, "active");
    verify(ui).showUsersTypingIndicator(channel, "alice", "active");
  }

  @Test
  void reactionObservedAppliesReactionWhenFeatureIsAvailable() throws Exception {
    Instant at = Instant.parse("2026-03-21T19:30:00Z");
    TargetRef channel = new TargetRef("libera", "#ircafe");
    when(negotiatedFeaturePort.isDraftReactAvailable("libera")).thenReturn(true);

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.MessageReactObserved(at, "alice", "#ircafe", ":wave:", "msg-1")));

    verify(ui).applyMessageReaction(channel, at, "alice", "msg-1", ":wave:");
  }

  @Test
  void modeSnapshotObservedRoutesToHandlerWithoutModeInterceptorIngest() throws Exception {
    IrcEvent.ChannelModeObserved snapshot =
        new IrcEvent.ChannelModeObserved(
            Instant.now(),
            "#ircafe",
            "",
            "+nrf [10j#R10]:5",
            IrcEvent.ChannelModeKind.SNAPSHOT,
            IrcEvent.ChannelModeProvenance.LIVE_MODE_EVENT);

    invokeOnServerIrcEvent(new ServerIrcEvent("libera", snapshot));

    verify(inboundModeEventHandler).handleChannelModeObserved("libera", snapshot);
    verify(interceptorIngestPort, never())
        .ingestEvent(
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            eq(InterceptorEventType.MODE));
  }

  @Test
  void modeDeltaObservedRoutesToHandlerAndRecordsModeInterceptorEvent() throws Exception {
    IrcEvent.ChannelModeObserved delta =
        new IrcEvent.ChannelModeObserved(
            Instant.now(),
            "#ircafe",
            "FurBot",
            "+o Arca",
            IrcEvent.ChannelModeKind.DELTA,
            IrcEvent.ChannelModeProvenance.LIVE_MODE_EVENT);

    invokeOnServerIrcEvent(new ServerIrcEvent("libera", delta));

    verify(inboundModeEventHandler).handleChannelModeObserved("libera", delta);
    verify(interceptorIngestPort)
        .ingestEvent(
            eq("libera"),
            eq("#ircafe"),
            eq("FurBot"),
            anyString(),
            eq("+o Arca"),
            eq(InterceptorEventType.MODE),
            eq(""));
  }

  @Test
  void duplicateChannelMessageByMsgIdIsSuppressedBeforeUiAndSideEffects() throws Exception {
    TargetRef chan = new TargetRef("libera", "#ircafe");
    when(targetCoordinator.getActiveTarget()).thenReturn(chan);
    when(irc.currentNick("libera")).thenReturn(java.util.Optional.of("bob"));

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.ChannelMessage(
                Instant.now(), "#ircafe", "alice", "hello", "dup-1", Map.of("msgid", "dup-1"))));
    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.ChannelMessage(
                Instant.now(),
                "#ircafe",
                "alice",
                "hello again",
                "dup-1",
                Map.of("msgid", "dup-1"))));

    verify(ui, times(1))
        .appendChatAt(
            eq(chan), any(), eq("alice"), anyString(), eq(false), eq("dup-1"), any(), any());
    verify(interceptorIngestPort, times(1))
        .ingestEvent(
            eq("libera"),
            eq("#ircafe"),
            eq("alice"),
            anyString(),
            anyString(),
            eq(InterceptorEventType.MESSAGE),
            eq("dup-1"));
    ArgumentCaptor<Object> published = ArgumentCaptor.forClass(Object.class);
    verify(applicationEventPublisher, times(1)).publishEvent(published.capture());
    IrcMediator.InboundMessageDedupDiagnostics event =
        assertInstanceOf(IrcMediator.InboundMessageDedupDiagnostics.class, published.getValue());
    assertEquals("libera", event.serverId());
    assertEquals("#ircafe", event.target());
    assertEquals("channel-message", event.eventType());
    assertEquals(1L, event.suppressedCount());
  }

  @Test
  void duplicatePrivateMessageFallsBackToTagMsgIdWhenMessageIdFieldIsBlank() throws Exception {
    TargetRef pm = new TargetRef("libera", "alice");
    when(targetCoordinator.allowPrivateAutoOpenFromInbound(eq(pm), eq(false))).thenReturn(false);

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.PrivateMessage(
                Instant.now(), "alice", "hello", "", Map.of("msgid", "pm-dup-1"))));
    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.PrivateMessage(
                Instant.now(), "alice", "hello again", "", Map.of("msgid", "pm-dup-1"))));

    verify(ui, times(1))
        .appendChatAt(eq(pm), any(), eq("alice"), anyString(), eq(false), anyString(), any());
    verify(interceptorIngestPort, times(1))
        .ingestEvent(
            eq("libera"),
            eq("pm:alice"),
            eq("alice"),
            anyString(),
            anyString(),
            eq(InterceptorEventType.PRIVATE_MESSAGE),
            eq("pm-dup-1"));
    verify(trayNotificationsPort, times(1)).notifyPrivateMessage("libera", "alice", "hello");
  }

  @Test
  void ctcpReceiveIngestsNormalizedCommandPayloadForInterceptors() throws Exception {
    TargetRef status = new TargetRef("libera", "status");
    when(targetCoordinator.safeStatusTarget()).thenReturn(status);
    when(targetCoordinator.getActiveTarget()).thenReturn(status);
    when(uiSettingsPort.get()).thenReturn(UiSettingsSnapshot.defaults());

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.CtcpRequestReceived(
                Instant.now(), "alice", "WODEN", "hello world", null)));

    verify(interceptorIngestPort)
        .ingestEvent(
            eq("libera"),
            eq("status"),
            eq("alice"),
            anyString(),
            eq("WODEN hello world"),
            eq(InterceptorEventType.CTCP),
            eq(""));
  }

  @Test
  void ctcpReceiveInActiveTargetModeDoesNotCreatePrivateMessagePeer() throws Exception {
    TargetRef status = new TargetRef("libera", "status");
    TargetRef active = new TargetRef("libera", "#ircafe");
    when(targetCoordinator.safeStatusTarget()).thenReturn(status);
    when(targetCoordinator.getActiveTarget()).thenReturn(active);
    when(uiSettingsPort.get()).thenReturn(UiSettingsSnapshot.defaults());

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera", new IrcEvent.CtcpRequestReceived(Instant.now(), "title", "TITLE", "", null)));

    verify(ui, never()).setPrivateMessageOnlineState("libera", "title", true);
  }

  @Test
  void ctcpReceiveWhenRoutedToPmMarksPrivateMessagePeerOnline() throws Exception {
    TargetRef status = new TargetRef("libera", "status");
    when(targetCoordinator.safeStatusTarget()).thenReturn(status);
    when(targetCoordinator.getActiveTarget()).thenReturn(status);
    when(uiSettingsPort.get())
        .thenReturn(
            UiSettingsSnapshotTestFixtures.builder()
                .ctcpRequestsInActiveTargetEnabled(false)
                .build());

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.CtcpRequestReceived(Instant.now(), "alice", "VERSION", "", null)));

    verify(ui).setPrivateMessageOnlineState("libera", "alice", true);
  }

  @Test
  void serverNoticeWithoutTargetRoutesToStatusEvenWhenPrivateTargetIsActive() throws Exception {
    TargetRef status = new TargetRef("libera", "status");
    TargetRef activePrivate = new TargetRef("libera", "title");
    when(targetCoordinator.safeStatusTarget()).thenReturn(status);
    when(targetCoordinator.getActiveTarget()).thenReturn(activePrivate);

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.Notice(
                Instant.now(), "server", "", "Last login from services", "", Map.of())));

    verify(ui)
        .appendNoticeAt(
            eq(status),
            any(),
            eq("(notice) server"),
            eq("Last login from services"),
            eq(""),
            eq(Map.of()));
    verify(ui, never())
        .appendNoticeAt(
            eq(activePrivate),
            any(),
            anyString(),
            anyString(),
            anyString(),
            org.mockito.ArgumentMatchers.<Map<String, String>>any());
  }

  @Test
  void selfNoticeWithoutTargetDoesNotFailInboundEventHandling() {
    TargetRef status = new TargetRef("libera", "status");
    when(targetCoordinator.safeStatusTarget()).thenReturn(status);
    when(targetCoordinator.getActiveTarget()).thenReturn(status);
    when(irc.currentNick("libera")).thenReturn(Optional.of("me"));

    assertDoesNotThrow(
        () ->
            invokeOnServerIrcEvent(
                new ServerIrcEvent(
                    "libera",
                    new IrcEvent.Notice(
                        Instant.now(), "me", "", "NOTICE → alice: heads up", "", Map.of()))));
  }

  @Test
  void ctcpReceivePassesCommandAndValueToIrcEventNotifier() throws Exception {
    TargetRef status = new TargetRef("libera", "status");
    when(targetCoordinator.safeStatusTarget()).thenReturn(status);
    when(targetCoordinator.getActiveTarget()).thenReturn(status);
    when(uiSettingsPort.get()).thenReturn(UiSettingsSnapshot.defaults());

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.CtcpRequestReceived(
                Instant.now(), "alice", "VERSION", "HexChat 2.16.2", null)));

    verify(ircEventNotifierPort)
        .notifyConfigured(
            eq(IrcEventNotificationRule.EventType.CTCP_RECEIVED),
            eq("libera"),
            eq((String) null),
            eq("alice"),
            eq(Boolean.FALSE),
            anyString(),
            eq("VERSION HexChat 2.16.2"),
            eq("libera"),
            eq("status"),
            eq("VERSION"),
            eq("HexChat 2.16.2"));
  }

  @Test
  void dccCtcpRequestIsHandledAsInboundOffer() throws Exception {
    TargetRef status = new TargetRef("libera", "status");
    Instant at = Instant.now();
    when(targetCoordinator.safeStatusTarget()).thenReturn(status);
    when(targetCoordinator.getActiveTarget()).thenReturn(status);
    when(outboundDccCommandService.handleInboundDccOffer(
            at, "libera", "alice", "CHAT chat 127.0.0.1 54321", false))
        .thenReturn(true);

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.CtcpRequestReceived(
                at, "alice", "DCC", "CHAT chat 127.0.0.1 54321", null)));

    verify(outboundDccCommandService)
        .handleInboundDccOffer(at, "libera", "alice", "CHAT chat 127.0.0.1 54321", false);
    verify(inboundIgnorePolicy)
        .decide(
            "libera",
            "alice",
            null,
            true,
            List.of("DCC", "CTCPS"),
            "",
            "CHAT chat 127.0.0.1 54321");
    verify(ui, never()).appendStatusAt(eq(status), any(), eq("(ctcp)"), anyString());
  }

  @Test
  void ctcpReceiveHardDropIgnoreDecisionSuppressesOutput() throws Exception {
    TargetRef status = new TargetRef("libera", "status");
    when(targetCoordinator.safeStatusTarget()).thenReturn(status);
    when(targetCoordinator.getActiveTarget()).thenReturn(status);
    when(uiSettingsPort.get()).thenReturn(UiSettingsSnapshot.defaults());
    when(inboundIgnorePolicy.decide(
            eq("libera"), eq("alice"), eq(null), eq(true), anyList(), eq(""), eq("VERSION")))
        .thenReturn(InboundIgnorePolicyPort.Decision.HARD_DROP);

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.CtcpRequestReceived(Instant.now(), "alice", "VERSION", "", null)));

    verify(ui, never()).appendStatusAt(eq(status), any(), eq("(ctcp)"), anyString());
    verify(ui, never()).appendSpoilerChatAt(eq(status), any(), eq("(ctcp)"), anyString());
    verify(interceptorIngestPort, never())
        .ingestEvent(
            eq("libera"),
            anyString(),
            eq("alice"),
            anyString(),
            anyString(),
            eq(InterceptorEventType.CTCP));
  }

  @Test
  void ruleMatchInActiveChannelStillRecordsNotificationWithoutUnreadHighlight() throws Exception {
    TargetRef chan = new TargetRef("libera", "#ircafe");
    when(targetCoordinator.getActiveTarget()).thenReturn(chan);
    when(notificationRuleMatcherPort.matchAll("deploy now"))
        .thenReturn(List.of(new NotificationRuleMatch("Rule A", "deploy", 0, 6, "#FF9900")));

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.ChannelMessage(Instant.now(), "#ircafe", "alice", "deploy now")));

    verify(ui).recordRuleMatch(eq(chan), eq("alice"), eq("Rule A"), anyString(), eq(""));
    verify(ui, never()).markHighlight(chan);
  }

  @Test
  void ruleMatchInBackgroundChannelRecordsNotificationAndUnreadHighlight() throws Exception {
    TargetRef active = new TargetRef("libera", "#other");
    TargetRef chan = new TargetRef("libera", "#ircafe");
    when(targetCoordinator.getActiveTarget()).thenReturn(active);
    when(notificationRuleMatcherPort.matchAll("deploy now"))
        .thenReturn(List.of(new NotificationRuleMatch("Rule A", "deploy", 0, 6, "#FF9900")));

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.ChannelMessage(Instant.now(), "#ircafe", "alice", "deploy now")));

    verify(ui).recordRuleMatch(eq(chan), eq("alice"), eq("Rule A"), anyString(), eq(""));
    verify(ui).markHighlight(chan);
  }

  @Test
  void extendedJoinSetnameUpdatesRosterWithoutTranscriptStatusLine() throws Exception {
    IrcEvent.UserSetNameObserved event =
        new IrcEvent.UserSetNameObserved(
            Instant.now(),
            "alice",
            "Alice Liddell",
            IrcEvent.UserSetNameObserved.Source.EXTENDED_JOIN);

    invokeOnServerIrcEvent(new ServerIrcEvent("libera", event));

    verify(targetCoordinator).onUserSetNameObserved("libera", event);
    verify(ui, never()).appendStatusAt(any(), any(), eq("(setname)"), anyString());
  }

  @Test
  void explicitSetnameStillAppendsStatusLine() throws Exception {
    when(targetCoordinator.sharedChannelTargetsForNick("libera", "alice")).thenReturn(List.of());
    IrcEvent.UserSetNameObserved event =
        new IrcEvent.UserSetNameObserved(
            Instant.now(), "alice", "Alice Liddell", IrcEvent.UserSetNameObserved.Source.SETNAME);

    invokeOnServerIrcEvent(new ServerIrcEvent("libera", event));

    verify(targetCoordinator).onUserSetNameObserved("libera", event);
    verify(ui)
        .appendStatusAt(any(), any(), eq("(setname)"), eq("alice set name to: Alice Liddell"));
  }

  @Test
  void readMarkerTimestampSelectorParsesAndAppliesEpoch() throws Exception {
    when(outboundBackendCapabilityPolicy.supportsReadMarker("libera")).thenReturn(true);
    when(irc.currentNick("libera")).thenReturn(java.util.Optional.of("me"));

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.ReadMarkerObserved(
                Instant.parse("2026-02-16T12:31:00.000Z"),
                "server",
                "#ircafe",
                "timestamp=2026-02-16T12:30:00.000Z")));

    verify(ui)
        .setReadMarker(
            new TargetRef("libera", "#ircafe"),
            Instant.parse("2026-02-16T12:30:00.000Z").toEpochMilli());
    verify(ui).clearUnread(new TargetRef("libera", "#ircafe"));
  }

  @Test
  void readMarkerWildcardAppliesZeroEpoch() throws Exception {
    when(outboundBackendCapabilityPolicy.supportsReadMarker("libera")).thenReturn(true);
    when(irc.currentNick("libera")).thenReturn(java.util.Optional.of("me"));

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.ReadMarkerObserved(
                Instant.parse("2026-02-16T12:31:00.000Z"), "server", "#ircafe", "*")));

    verify(ui).setReadMarker(new TargetRef("libera", "#ircafe"), 0L);
    verify(ui).clearUnread(new TargetRef("libera", "#ircafe"));
  }

  @Test
  void joinedChannelSyncsRuntimeAutoJoinForReconnect() throws Exception {
    when(targetCoordinator.onJoinedChannel("libera", "#ircafe")).thenReturn(true);

    invokeOnServerIrcEvent(
        new ServerIrcEvent("libera", new IrcEvent.JoinedChannel(Instant.now(), "#ircafe")));

    verify(runtimeConfig).rememberJoinedChannel("libera", "#ircafe");
    verify(targetCoordinator).syncRuntimeAutoJoinForReconnect("libera");
  }

  @Test
  void joinedChannelOnQuasselSkipsRuntimeAutoJoinSync() throws Exception {
    when(targetCoordinator.onJoinedChannel("quassel", "#ircafe{net:5}")).thenReturn(true);
    when(serverRegistry.find("quassel"))
        .thenReturn(
            Optional.of(serverWithBackend("quassel", IrcProperties.Server.Backend.QUASSEL_CORE)));

    invokeOnServerIrcEvent(
        new ServerIrcEvent("quassel", new IrcEvent.JoinedChannel(Instant.now(), "#ircafe{net:5}")));

    verify(runtimeConfig, never()).rememberJoinedChannel("quassel", "#ircafe{net:5}");
    verify(targetCoordinator, never()).syncRuntimeAutoJoinForReconnect("quassel");
  }

  @Test
  void channelRedirectRemapsJoinOriginAndInitiatesJoinOnRedirectTarget() throws Exception {
    TargetRef origin = new TargetRef("libera", "status");
    when(joinRoutingState.recentOriginIfFresh("libera", "#old", Duration.ofSeconds(15)))
        .thenReturn(origin);

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.ChannelRedirected(
                Instant.now(), "#old", "#new", 470, "Forwarding to another channel")));

    verify(joinRoutingState).rememberOrigin("libera", "#new", origin);
    verify(joinRoutingState).clear("libera", "#old");
    verify(runtimeConfig).rememberJoinedChannel("libera", "#new");
    verify(targetCoordinator).joinChannel(new TargetRef("libera", "#new"));
  }

  @Test
  void channelRedirectOnQuasselSkipsPersistingJoinedChannel() throws Exception {
    TargetRef origin = new TargetRef("quassel", "status");
    when(joinRoutingState.recentOriginIfFresh("quassel", "#old", Duration.ofSeconds(15)))
        .thenReturn(origin);
    when(serverRegistry.find("quassel"))
        .thenReturn(
            Optional.of(serverWithBackend("quassel", IrcProperties.Server.Backend.QUASSEL_CORE)));

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "quassel",
            new IrcEvent.ChannelRedirected(
                Instant.now(), "#old", "#new", 470, "Forwarding to another channel")));

    verify(joinRoutingState).rememberOrigin("quassel", "#new", origin);
    verify(joinRoutingState).clear("quassel", "#old");
    verify(runtimeConfig, never()).rememberJoinedChannel("quassel", "#new");
    verify(targetCoordinator).joinChannel(new TargetRef("quassel", "#new"));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void noSuchNickServerResponseFailsMatchingPendingPmAndAppendsPmError(boolean action)
      throws Exception {
    TargetRef pm = new TargetRef("libera", "ghost");
    Instant at = Instant.parse("2026-03-02T18:53:57Z");
    PendingEchoMessagePort.PendingOutboundChat pending =
        new PendingEchoMessagePort.PendingOutboundChat(
            "pending-1", pm, "Birbasaurus", "pie", at, action);
    when(pendingEchoMessageState.consumeOldestByTarget(eq(pm))).thenReturn(Optional.of(pending));

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.ServerResponseLine(
                at,
                401,
                "No such nick/channel",
                ":osmium.libera.chat 401 me ghost :No such nick/channel")));

    if (action) {
      verify(ui)
          .failPendingOutgoingAction(
              eq(pm),
              eq("pending-1"),
              eq(at),
              eq("Birbasaurus"),
              eq("pie"),
              eq("[401] No such nick/channel"));
    } else {
      verify(ui)
          .failPendingOutgoingChat(
              eq(pm),
              eq("pending-1"),
              eq(at),
              eq("Birbasaurus"),
              eq("pie"),
              eq("[401] No such nick/channel"));
    }
    verify(ui)
        .appendErrorAt(
            eq(pm),
            eq(at),
            eq("(send)"),
            eq("Cannot deliver to ghost [401]: No such nick/channel"));
  }

  @Test
  void noSuchNickWithoutMatchingPendingDoesNotAppendPmError() throws Exception {
    TargetRef pm = new TargetRef("libera", "ghost");
    Instant at = Instant.parse("2026-03-02T18:53:57Z");
    when(pendingEchoMessageState.consumeOldestByTarget(eq(pm))).thenReturn(Optional.empty());

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.ServerResponseLine(
                at,
                401,
                "No such nick/channel",
                ":osmium.libera.chat 401 me ghost :No such nick/channel")));

    verify(ui, never())
        .failPendingOutgoingChat(eq(pm), anyString(), any(), anyString(), anyString(), anyString());
    verify(ui, never()).appendErrorAt(eq(pm), any(), eq("(send)"), anyString());
  }

  @Test
  void preparedNickListFinishesWithoutRepeatingRosterWork() throws Exception {
    IrcEvent.NickListUpdated roster =
        new IrcEvent.NickListUpdated(
            Instant.parse("2026-09-03T12:00:00Z"),
            "#linux",
            List.of(new IrcEvent.NickInfo("alice", "@", "alice!user@host")),
            1,
            1);

    invokeOnServerIrcEvent(new ServerIrcEvent("libera", roster));

    verify(targetCoordinator).prepareNickListUpdated("libera", roster);
    verify(targetCoordinator).finishNickListUpdated("libera", roster);
    verify(targetCoordinator, never()).onNickListUpdated("libera", roster);
  }

  private void invokeHandleOutgoingLine(String raw) throws Exception {
    Method method = IrcMediator.class.getDeclaredMethod("handleOutgoingLine", String.class);
    method.setAccessible(true);
    method.invoke(mediator, raw);
  }

  private void invokeOnServerIrcEvent(ServerIrcEvent event) throws Exception {
    Method method = IrcMediator.class.getDeclaredMethod("onServerIrcEvent", ServerIrcEvent.class);
    method.setAccessible(true);
    method.invoke(mediator, event);
  }

  private static IrcProperties.Server serverWithBackend(
      String id, IrcProperties.Server.Backend backend) {
    return IrcPropertiesTestFixtures.serverBuilder(id)
        .host("core.example.net")
        .port(4242)
        .tls(false)
        .backend(backend)
        .build();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void channelActionSelfEchoResolvesPendingOrAppendsIfPruned(boolean resolved) throws Exception {
    TargetRef channel = new TargetRef("libera", "#ircafe");
    Instant at = Instant.now();
    Map<String, String> tags = Map.of("msgid", "action-echo");
    var pending =
        new PendingEchoMessagePort.PendingOutboundChat(
            "pending-action", channel, "bob", "waves", at, true);
    when(irc.currentNick("libera")).thenReturn(Optional.of("bob"));
    when(targetCoordinator.getActiveTarget()).thenReturn(channel);
    when(pendingEchoMessageState.consumeActionByTargetAndText(channel, "bob", "waves"))
        .thenReturn(Optional.of(pending));
    when(ui.resolvePendingOutgoingAction(
            channel, "pending-action", at, "bob", "waves", "action-echo", tags))
        .thenReturn(resolved);

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.ChannelAction(at, "#ircafe", "bob", "waves", "action-echo", tags)));
    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera",
            new IrcEvent.ChannelAction(at, "#ircafe", "bob", "waves", "action-echo", tags)));

    verify(ui)
        .resolvePendingOutgoingAction(
            channel, "pending-action", at, "bob", "waves", "action-echo", tags);
    verify(ui, resolved ? never() : times(1))
        .appendActionAt(channel, at, "bob", "waves", true, "action-echo", tags);
    verify(ui, never())
        .appendActionAt(
            eq(channel), eq(at), eq("bob"), eq("waves"), eq(false), anyString(), any(), any());
    verify(pendingEchoMessageState, never())
        .consumeByTargetAndText(any(), anyString(), anyString());
  }

  @ParameterizedTest
  @CsvSource({"false,false", "false,true", "true,false", "true,true"})
  void privateActionSelfEchoResolvesOnOriginalPeerWithOrWithoutTargetHint(
      boolean hasHint, boolean autoOpen) throws Exception {
    TargetRef pm = new TargetRef("libera", "alice");
    TargetRef fallback = hasHint ? pm : new TargetRef("libera", "bob");
    Instant at = Instant.now();
    Map<String, String> tags =
        hasHint
            ? Map.of("msgid", "action-echo", "ircafe/pm-target", "alice")
            : Map.of("msgid", "action-echo");
    var pending =
        new PendingEchoMessagePort.PendingOutboundChat(
            "pending-action", pm, "bob", "waves", at, true);
    when(targetCoordinator.allowPrivateAutoOpenFromInbound(fallback, true)).thenReturn(autoOpen);
    when(irc.currentNick("libera")).thenReturn(Optional.of("bob"));
    if (hasHint) {
      when(pendingEchoMessageState.consumeActionByTargetAndText(fallback, "bob", "waves"))
          .thenReturn(Optional.of(pending));
    } else {
      when(pendingEchoMessageState.consumePrivateActionFallback("libera", "bob", "waves"))
          .thenReturn(Optional.of(pending));
    }
    when(ui.resolvePendingOutgoingAction(
            pm, "pending-action", at, "bob", "waves", "action-echo", tags))
        .thenReturn(true);

    invokeOnServerIrcEvent(
        new ServerIrcEvent(
            "libera", new IrcEvent.PrivateAction(at, "bob", "waves", "action-echo", tags)));

    verify(ui)
        .resolvePendingOutgoingAction(
            pm, "pending-action", at, "bob", "waves", "action-echo", tags);
    verify(ui, never())
        .appendActionAt(any(), any(), anyString(), anyString(), anyBoolean(), anyString(), any());
  }

  @Test
  void actionFromAnotherUserDoesNotConsumeOwnPendingAction() throws Exception {
    TargetRef channel = new TargetRef("libera", "#ircafe");
    Instant at = Instant.now();
    when(irc.currentNick("libera")).thenReturn(Optional.of("bob"));
    invokeOnServerIrcEvent(
        new ServerIrcEvent("libera", new IrcEvent.ChannelAction(at, "#ircafe", "alice", "waves")));
    verify(pendingEchoMessageState, never())
        .consumeActionByTargetAndText(any(), anyString(), anyString());
    verify(ui).appendActionAt(channel, at, "alice", "waves", false, "", Map.of(), null);
  }

  @Test
  void disconnectedEventFailsPendingActions() throws Exception {
    TargetRef channel = new TargetRef("libera", "#ircafe");
    Instant at = Instant.now();
    var pending =
        new PendingEchoMessagePort.PendingOutboundChat(
            "pending-action", channel, "bob", "waves", at, true);
    when(pendingEchoMessageState.drainServer("libera")).thenReturn(List.of(pending));
    invokeOnServerIrcEvent(new ServerIrcEvent("libera", new IrcEvent.Disconnected(at, "closed")));
    verify(ui)
        .failPendingOutgoingAction(
            eq(channel),
            eq("pending-action"),
            any(),
            eq("bob"),
            eq("waves"),
            eq("disconnected before echo"));
    verify(ui, never())
        .failPendingOutgoingChat(any(), anyString(), any(), anyString(), anyString(), anyString());
  }

  @Test
  void timedOutPendingActionUsesActionFailureRendering() {
    TargetRef channel = new TargetRef("libera", "#ircafe");
    var pending =
        new PendingEchoMessagePort.PendingOutboundChat(
            "pending-action", channel, "bob", "waves", Instant.now().minusSeconds(60), true);
    when(pendingEchoMessageState.collectTimedOut(any(), anyInt(), any()))
        .thenReturn(List.of(pending));
    mediatorServerStatusEventHandler.handlePendingEchoTimeouts();
    verify(ui)
        .failPendingOutgoingAction(
            eq(channel),
            eq("pending-action"),
            any(),
            eq("bob"),
            eq("waves"),
            contains("Timed out waiting for server echo"));
    verify(ui, never())
        .failPendingOutgoingChat(any(), anyString(), any(), anyString(), anyString(), anyString());
  }
}

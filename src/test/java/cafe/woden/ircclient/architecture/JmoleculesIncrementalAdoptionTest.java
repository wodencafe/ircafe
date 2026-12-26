package cafe.woden.ircclient.architecture;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import cafe.woden.ircclient.app.api.ActiveTargetPort;
import cafe.woden.ircclient.app.api.BackendEditorProfileSpec;
import cafe.woden.ircclient.app.api.ChannelMetadataPort;
import cafe.woden.ircclient.app.api.ChatHistoryBatchEventsPort;
import cafe.woden.ircclient.app.api.ChatHistoryIngestEventsPort;
import cafe.woden.ircclient.app.api.ChatHistoryIngestionPort;
import cafe.woden.ircclient.app.api.ChatTranscriptHistoryPort;
import cafe.woden.ircclient.app.api.InterceptorIngestPort;
import cafe.woden.ircclient.app.api.IrcEventNotifierPort;
import cafe.woden.ircclient.app.api.MediatorControlPort;
import cafe.woden.ircclient.app.api.MonitorFallbackPort;
import cafe.woden.ircclient.app.api.MonitorRosterPort;
import cafe.woden.ircclient.app.api.NotificationRuleMatch;
import cafe.woden.ircclient.app.api.NotificationRuleMatcherPort;
import cafe.woden.ircclient.app.api.PresenceEvent;
import cafe.woden.ircclient.app.api.PrivateMessageRequest;
import cafe.woden.ircclient.app.api.QuasselNetworkManagerAction;
import cafe.woden.ircclient.app.api.TargetChatHistoryPort;
import cafe.woden.ircclient.app.api.TargetLogMaintenancePort;
import cafe.woden.ircclient.app.api.TrayNotificationsPort;
import cafe.woden.ircclient.app.api.UiChannelListPort;
import cafe.woden.ircclient.app.api.UiEventPort;
import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.app.api.UiPromptPort;
import cafe.woden.ircclient.app.api.UiSettingsPort;
import cafe.woden.ircclient.app.api.UiSettingsSnapshot;
import cafe.woden.ircclient.app.api.UiTranscriptPort;
import cafe.woden.ircclient.app.api.UiViewStatePort;
import cafe.woden.ircclient.app.api.UserActionRequest;
import cafe.woden.ircclient.app.api.ZncPlaybackEventsPort;
import cafe.woden.ircclient.app.commands.BackendNamedCommandParser;
import cafe.woden.ircclient.app.commands.CommandParser;
import cafe.woden.ircclient.app.commands.FilterCommandParser;
import cafe.woden.ircclient.app.commands.UserCommandAliasEngine;
import cafe.woden.ircclient.app.commands.UserCommandAliasesBus;
import cafe.woden.ircclient.app.commands.UserCommandAliasesPort;
import cafe.woden.ircclient.app.core.ApplicationShutdownCoordinator;
import cafe.woden.ircclient.app.core.ConnectionCoordinator;
import cafe.woden.ircclient.app.core.IrcMediator;
import cafe.woden.ircclient.app.core.MediatorConnectionSubscriptionBinder;
import cafe.woden.ircclient.app.core.MediatorHistoryIngestOrchestrator;
import cafe.woden.ircclient.app.core.MediatorUiSubscriptionBinder;
import cafe.woden.ircclient.app.core.TargetCoordinator;
import cafe.woden.ircclient.app.core.mode.InboundModeEventHandler;
import cafe.woden.ircclient.app.core.mode.JoinModeBurstService;
import cafe.woden.ircclient.app.core.mode.ModeFormattingService;
import cafe.woden.ircclient.app.outbound.OutboundCommandDispatcher;
import cafe.woden.ircclient.app.outbound.dispatch.OutboundCommandRegistrar;
import cafe.woden.ircclient.app.outbound.filter.LocalFilterCommandHandler;
import cafe.woden.ircclient.app.outbound.upload.spi.SemanticUploadCommandHandler;
import cafe.woden.ircclient.bouncer.api.BouncerAutoConnectStore;
import cafe.woden.ircclient.bouncer.api.BouncerConnectionPort;
import cafe.woden.ircclient.bouncer.api.BouncerDiscoveryEventPort;
import cafe.woden.ircclient.bouncer.backend.AbstractBouncerAutoConnectStore;
import cafe.woden.ircclient.bouncer.backend.BouncerNetworkDiscoveryOrchestrator;
import cafe.woden.ircclient.bouncer.internal.BouncerBackendRegistry;
import cafe.woden.ircclient.bouncer.internal.BouncerDiscoveryEventDispatcher;
import cafe.woden.ircclient.bouncer.internal.GenericBouncerAutoConnectStore;
import cafe.woden.ircclient.bouncer.internal.GenericBouncerEphemeralNetworkImporter;
import cafe.woden.ircclient.config.api.ApplicationRootVisibilityConfigPort;
import cafe.woden.ircclient.config.api.BouncerDiscoveryConfigPort;
import cafe.woden.ircclient.config.api.ChatAppearanceRuntimeConfigPort;
import cafe.woden.ircclient.config.api.ConnectionRuntimeConfigPort;
import cafe.woden.ircclient.config.api.CtcpReplyRuntimeConfigPort;
import cafe.woden.ircclient.config.api.DiagnosticsRuntimeConfigPort;
import cafe.woden.ircclient.config.api.DockLayoutRuntimeConfigPort;
import cafe.woden.ircclient.config.api.EmbedLoadPolicyConfigPort;
import cafe.woden.ircclient.config.api.FilterSettingsConfigPort;
import cafe.woden.ircclient.config.api.IgnoreRulesConfigPort;
import cafe.woden.ircclient.config.api.InstalledPluginProblem;
import cafe.woden.ircclient.config.api.InterceptorConfigPort;
import cafe.woden.ircclient.config.api.InviteAutoJoinConfigPort;
import cafe.woden.ircclient.config.api.IrcSessionRuntimeConfigPort;
import cafe.woden.ircclient.config.api.Ircv3StsPolicyConfigPort;
import cafe.woden.ircclient.config.api.MonitorRosterConfigPort;
import cafe.woden.ircclient.config.api.NickColorOverridesConfigPort;
import cafe.woden.ircclient.config.api.NotificationRule;
import cafe.woden.ircclient.config.api.PreferredNickRuntimeConfigPort;
import cafe.woden.ircclient.config.api.QuitMessageRuntimeConfigPort;
import cafe.woden.ircclient.config.api.RuntimeConfigPathPort;
import cafe.woden.ircclient.config.api.SelectedTargetRuntimeConfigPort;
import cafe.woden.ircclient.config.api.ServerAutoConnectRuntimeConfigPort;
import cafe.woden.ircclient.config.api.ServerTreeAppearanceRuntimeConfigPort;
import cafe.woden.ircclient.config.api.ServerTreeBuiltInVisibilityConfigPort;
import cafe.woden.ircclient.config.api.ServerTreeChannelStateConfigPort;
import cafe.woden.ircclient.config.api.ServerTreeLayoutConfigPort;
import cafe.woden.ircclient.config.api.ServerTreeRuntimeConfigPort;
import cafe.woden.ircclient.config.api.ThemeAppearanceRuntimeConfigPort;
import cafe.woden.ircclient.config.api.TrayCloseHintRuntimeConfigPort;
import cafe.woden.ircclient.config.api.UiSettingsRuntimeConfigPort;
import cafe.woden.ircclient.config.api.UserCommandAliasesConfigPort;
import cafe.woden.ircclient.config.runtime.RuntimeConfigStore;
import cafe.woden.ircclient.config.servers.EphemeralServerRegistry;
import cafe.woden.ircclient.config.servers.ServerCatalog;
import cafe.woden.ircclient.config.servers.ServerRegistry;
import cafe.woden.ircclient.dcc.internal.DccTransferStore;
import cafe.woden.ircclient.diagnostics.api.RuntimeDiagnosticEvent;
import cafe.woden.ircclient.diagnostics.internal.ApplicationDiagnosticsService;
import cafe.woden.ircclient.diagnostics.internal.AssertjSwingDiagnosticsService;
import cafe.woden.ircclient.diagnostics.internal.JfrRuntimeEventsService;
import cafe.woden.ircclient.diagnostics.internal.JfrSnapshotSummarizer;
import cafe.woden.ircclient.diagnostics.internal.JhiccupDiagnosticsService;
import cafe.woden.ircclient.diagnostics.internal.RuntimeJfrService;
import cafe.woden.ircclient.diagnostics.internal.SpringRuntimeEventsService;
import cafe.woden.ircclient.ignore.api.IgnoreListCommandPort;
import cafe.woden.ircclient.ignore.api.IgnoreListQueryPort;
import cafe.woden.ircclient.ignore.api.InboundIgnorePolicyPort;
import cafe.woden.ircclient.ignore.internal.IgnoreListService;
import cafe.woden.ircclient.ignore.internal.IgnoreStatusService;
import cafe.woden.ircclient.ignore.internal.InboundIgnorePolicy;
import cafe.woden.ircclient.interceptors.api.InterceptorHit;
import cafe.woden.ircclient.interceptors.internal.InterceptorStore;
import cafe.woden.ircclient.irc.ChatHistoryEntry;
import cafe.woden.ircclient.irc.ServerIrcEvent;
import cafe.woden.ircclient.irc.adapter.BouncerIrcConnectionPortAdapter;
import cafe.woden.ircclient.irc.adapter.IrcConnectionLifecyclePortAdapter;
import cafe.woden.ircclient.irc.adapter.IrcCurrentNickPortAdapter;
import cafe.woden.ircclient.irc.adapter.IrcEchoCapabilityPortAdapter;
import cafe.woden.ircclient.irc.adapter.IrcLagProbePortAdapter;
import cafe.woden.ircclient.irc.adapter.IrcMediatorInteractionPortAdapter;
import cafe.woden.ircclient.irc.adapter.IrcNegotiatedFeaturePortAdapter;
import cafe.woden.ircclient.irc.adapter.IrcReadMarkerPortAdapter;
import cafe.woden.ircclient.irc.adapter.IrcShutdownPortAdapter;
import cafe.woden.ircclient.irc.adapter.IrcTargetMembershipPortAdapter;
import cafe.woden.ircclient.irc.adapter.IrcTypingPortAdapter;
import cafe.woden.ircclient.irc.backend.BackendRoutingIrcClientService;
import cafe.woden.ircclient.irc.backend.IrcBackendRuntimeClientService;
import cafe.woden.ircclient.irc.backend.IrcHeartbeatMaintenanceService;
import cafe.woden.ircclient.irc.client.IrcClientService;
import cafe.woden.ircclient.irc.enrichment.UserInfoEnrichmentPlanner;
import cafe.woden.ircclient.irc.enrichment.UserInfoEnrichmentService;
import cafe.woden.ircclient.irc.ircv3.Ircv3StsPolicyService;
import cafe.woden.ircclient.irc.matrix.MatrixIrcClientService;
import cafe.woden.ircclient.irc.pircbotx.client.*;
import cafe.woden.ircclient.irc.pircbotx.client.PircbotxBotFactory;
import cafe.woden.ircclient.irc.pircbotx.client.PircbotxIrcClientService;
import cafe.woden.ircclient.irc.pircbotx.parse.PircbotxInputParserHookInstaller;
import cafe.woden.ircclient.irc.playback.NoOpPlaybackCursorProvider;
import cafe.woden.ircclient.irc.playback.PlaybackCursorProviderConfig;
import cafe.woden.ircclient.irc.port.IrcConnectionLifecyclePort;
import cafe.woden.ircclient.irc.port.IrcCurrentNickPort;
import cafe.woden.ircclient.irc.port.IrcEchoCapabilityPort;
import cafe.woden.ircclient.irc.port.IrcLagProbePort;
import cafe.woden.ircclient.irc.port.IrcMediatorInteractionPort;
import cafe.woden.ircclient.irc.port.IrcNegotiatedFeaturePort;
import cafe.woden.ircclient.irc.port.IrcReadMarkerPort;
import cafe.woden.ircclient.irc.port.IrcShutdownPort;
import cafe.woden.ircclient.irc.port.IrcTargetMembershipPort;
import cafe.woden.ircclient.irc.port.IrcTypingPort;
import cafe.woden.ircclient.irc.quassel.QuasselCoreIrcClientService;
import cafe.woden.ircclient.irc.roster.UserListPort;
import cafe.woden.ircclient.irc.roster.UserhostQueryService;
import cafe.woden.ircclient.irc.soju.SojuAutoConnectStore;
import cafe.woden.ircclient.irc.soju.SojuEphemeralNetworkImporter;
import cafe.woden.ircclient.irc.znc.ZncAutoConnectStore;
import cafe.woden.ircclient.irc.znc.ZncEphemeralNetworkImporter;
import cafe.woden.ircclient.logging.history.ChatHistoryTranscriptPort;
import cafe.woden.ircclient.logging.history.LoadOlderResult;
import cafe.woden.ircclient.logging.history.LogCursor;
import cafe.woden.ircclient.logging.internal.LogLine;
import cafe.woden.ircclient.logging.internal.history.ChatHistoryIngestResult;
import cafe.woden.ircclient.logging.viewer.ChatLogViewerQuery;
import cafe.woden.ircclient.logging.viewer.ChatLogViewerResult;
import cafe.woden.ircclient.logging.viewer.ChatLogViewerRow;
import cafe.woden.ircclient.model.FilterScopeOverride;
import cafe.woden.ircclient.model.InterceptorDefinition;
import cafe.woden.ircclient.model.InterceptorRule;
import cafe.woden.ircclient.model.IrcEventNotificationRule;
import cafe.woden.ircclient.model.RegexSpec;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.model.UserCommandAlias;
import cafe.woden.ircclient.monitor.internal.MonitorIsonFallbackService;
import cafe.woden.ircclient.monitor.internal.MonitorListService;
import cafe.woden.ircclient.monitor.internal.MonitorSyncService;
import cafe.woden.ircclient.net.internal.NetHeartbeatBootstrap;
import cafe.woden.ircclient.net.internal.NetProxyBootstrap;
import cafe.woden.ircclient.net.internal.NetTlsBootstrap;
import cafe.woden.ircclient.net.internal.ServerProxyResolver;
import cafe.woden.ircclient.notifications.internal.IrcEventNotificationRulesBus;
import cafe.woden.ircclient.notifications.internal.IrcEventNotificationService;
import cafe.woden.ircclient.notifications.internal.NotificationRuleMatcher;
import cafe.woden.ircclient.notifications.internal.NotificationStore;
import cafe.woden.ircclient.notify.api.NotificationSoundPort;
import cafe.woden.ircclient.notify.api.PushyNotificationPort;
import cafe.woden.ircclient.notify.pushy.PushyNotificationService;
import cafe.woden.ircclient.notify.pushy.PushySettingsBus;
import cafe.woden.ircclient.notify.sound.NotificationSoundService;
import cafe.woden.ircclient.notify.sound.NotificationSoundSettingsBus;
import cafe.woden.ircclient.perform.internal.PerformOnConnectService;
import cafe.woden.ircclient.state.api.AwayRoutingPort;
import cafe.woden.ircclient.state.api.ChannelFlagModeStatePort;
import cafe.woden.ircclient.state.api.ChatHistoryRequestRoutingPort;
import cafe.woden.ircclient.state.api.CtcpRoutingPort;
import cafe.woden.ircclient.state.api.JoinRoutingPort;
import cafe.woden.ircclient.state.api.LabeledResponseRoutingPort;
import cafe.woden.ircclient.state.api.ModeRoutingPort;
import cafe.woden.ircclient.state.api.ModeVocabulary;
import cafe.woden.ircclient.state.api.PendingEchoMessagePort;
import cafe.woden.ircclient.state.api.PendingInvitePort;
import cafe.woden.ircclient.state.api.RecentStatusModePort;
import cafe.woden.ircclient.state.api.WhoisRoutingPort;
import cafe.woden.ircclient.state.internal.AwayRoutingState;
import cafe.woden.ircclient.state.internal.AwayStatusStore;
import cafe.woden.ircclient.state.internal.ChannelFlagModeState;
import cafe.woden.ircclient.state.internal.ChatHistoryRequestRoutingState;
import cafe.woden.ircclient.state.internal.CtcpRoutingState;
import cafe.woden.ircclient.state.internal.JoinRoutingState;
import cafe.woden.ircclient.state.internal.LabeledResponseRoutingState;
import cafe.woden.ircclient.state.internal.ModeRoutingState;
import cafe.woden.ircclient.state.internal.PendingEchoMessageState;
import cafe.woden.ircclient.state.internal.PendingInviteState;
import cafe.woden.ircclient.state.internal.RecentStatusModeState;
import cafe.woden.ircclient.state.internal.WhoisRoutingState;
import cafe.woden.ircclient.ui.adapter.SwingUiEventAdapter;
import cafe.woden.ircclient.ui.adapter.SwingUiPort;
import java.lang.annotation.Annotation;
import org.jmolecules.architecture.layered.ApplicationLayer;
import org.jmolecules.architecture.layered.DomainLayer;
import org.jmolecules.architecture.layered.InfrastructureLayer;
import org.jmolecules.architecture.layered.InterfaceLayer;
import org.jmolecules.ddd.annotation.ValueObject;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.stereotype.Component;

class JmoleculesIncrementalAdoptionTest {

  @Test
  void layeredMarkersArePresentOnInitialBoundaryTypes() {
    assertAnnotated(UiEventPort.class, ApplicationLayer.class);
    assertAnnotated(UiPort.class, ApplicationLayer.class);
    assertAnnotated(UiPromptPort.class, ApplicationLayer.class);
    assertAnnotated(UiChannelListPort.class, ApplicationLayer.class);
    assertAnnotated(UiTranscriptPort.class, ApplicationLayer.class);
    assertAnnotated(UiViewStatePort.class, ApplicationLayer.class);
    assertAnnotated(IrcClientService.class, ApplicationLayer.class);
    assertAnnotated(IrcMediator.class, ApplicationLayer.class);
    assertAnnotated(ConnectionCoordinator.class, ApplicationLayer.class);
    assertAnnotated(TargetCoordinator.class, ApplicationLayer.class);
    assertAnnotated(ApplicationShutdownCoordinator.class, ApplicationLayer.class);
    assertAnnotated(InboundModeEventHandler.class, ApplicationLayer.class);
    assertAnnotated(JoinModeBurstService.class, ApplicationLayer.class);
    assertAnnotated(ModeFormattingService.class, ApplicationLayer.class);
    assertAnnotated(MediatorConnectionSubscriptionBinder.class, ApplicationLayer.class);
    assertAnnotated(MediatorUiSubscriptionBinder.class, ApplicationLayer.class);
    assertAnnotated(MediatorHistoryIngestOrchestrator.class, ApplicationLayer.class);
    assertAnnotated(NotificationStore.class, ApplicationLayer.class);
    assertAnnotated(WhoisRoutingState.class, ApplicationLayer.class);
    assertAnnotated(CtcpRoutingState.class, ApplicationLayer.class);
    assertAnnotated(ModeRoutingState.class, ApplicationLayer.class);
    assertAnnotated(AwayRoutingState.class, ApplicationLayer.class);
    assertAnnotated(ChatHistoryRequestRoutingState.class, ApplicationLayer.class);
    assertAnnotated(JoinRoutingState.class, ApplicationLayer.class);
    assertAnnotated(LabeledResponseRoutingState.class, ApplicationLayer.class);
    assertAnnotated(PendingEchoMessageState.class, ApplicationLayer.class);
    assertAnnotated(PendingInviteState.class, ApplicationLayer.class);
    assertAnnotated(ChannelFlagModeState.class, ApplicationLayer.class);
    assertAnnotated(RecentStatusModeState.class, ApplicationLayer.class);
    assertAnnotated(ApplicationDiagnosticsService.class, ApplicationLayer.class);
    assertAnnotated(AssertjSwingDiagnosticsService.class, ApplicationLayer.class);
    assertAnnotated(JhiccupDiagnosticsService.class, ApplicationLayer.class);
    assertAnnotated(RuntimeJfrService.class, ApplicationLayer.class);
    assertAnnotated(JfrRuntimeEventsService.class, ApplicationLayer.class);
    assertAnnotated(SpringRuntimeEventsService.class, ApplicationLayer.class);
    assertAnnotated(MediatorControlPort.class, ApplicationLayer.class);
    assertAnnotated(ActiveTargetPort.class, ApplicationLayer.class);
    assertAnnotated(TrayNotificationsPort.class, ApplicationLayer.class);
    assertAnnotated(UiSettingsPort.class, ApplicationLayer.class);
    assertAnnotated(InboundIgnorePolicyPort.class, ApplicationLayer.class);
    assertAnnotated(IgnoreListQueryPort.class, ApplicationLayer.class);
    assertAnnotated(IgnoreListCommandPort.class, ApplicationLayer.class);
    assertAnnotated(ChatHistoryIngestionPort.class, ApplicationLayer.class);
    assertAnnotated(ChatHistoryIngestEventsPort.class, ApplicationLayer.class);
    assertAnnotated(ChatHistoryBatchEventsPort.class, ApplicationLayer.class);
    assertAnnotated(ZncPlaybackEventsPort.class, ApplicationLayer.class);
    assertAnnotated(TargetChatHistoryPort.class, ApplicationLayer.class);
    assertAnnotated(TargetLogMaintenancePort.class, ApplicationLayer.class);
    assertAnnotated(ChatTranscriptHistoryPort.class, ApplicationLayer.class);
    assertAnnotated(ChannelMetadataPort.class, ApplicationLayer.class);
    assertAnnotated(InterceptorIngestPort.class, ApplicationLayer.class);
    assertAnnotated(IrcEventNotifierPort.class, ApplicationLayer.class);
    assertAnnotated(NotificationRuleMatcherPort.class, ApplicationLayer.class);
    assertAnnotated(MonitorFallbackPort.class, ApplicationLayer.class);
    assertAnnotated(MonitorRosterPort.class, ApplicationLayer.class);
    assertAnnotated(IrcConnectionLifecyclePort.class, ApplicationLayer.class);
    assertAnnotated(IrcCurrentNickPort.class, ApplicationLayer.class);
    assertAnnotated(IrcEchoCapabilityPort.class, ApplicationLayer.class);
    assertAnnotated(IrcLagProbePort.class, ApplicationLayer.class);
    assertAnnotated(IrcMediatorInteractionPort.class, ApplicationLayer.class);
    assertAnnotated(IrcNegotiatedFeaturePort.class, ApplicationLayer.class);
    assertAnnotated(IrcReadMarkerPort.class, ApplicationLayer.class);
    assertAnnotated(IrcShutdownPort.class, ApplicationLayer.class);
    assertAnnotated(IrcTargetMembershipPort.class, ApplicationLayer.class);
    assertAnnotated(IrcTypingPort.class, ApplicationLayer.class);
    assertAnnotated(AwayRoutingPort.class, ApplicationLayer.class);
    assertAnnotated(CtcpRoutingPort.class, ApplicationLayer.class);
    assertAnnotated(ChatHistoryRequestRoutingPort.class, ApplicationLayer.class);
    assertAnnotated(JoinRoutingPort.class, ApplicationLayer.class);
    assertAnnotated(LabeledResponseRoutingPort.class, ApplicationLayer.class);
    assertAnnotated(ModeRoutingPort.class, ApplicationLayer.class);
    assertAnnotated(PendingEchoMessagePort.class, ApplicationLayer.class);
    assertAnnotated(PendingInvitePort.class, ApplicationLayer.class);
    assertAnnotated(WhoisRoutingPort.class, ApplicationLayer.class);
    assertAnnotated(ChannelFlagModeStatePort.class, ApplicationLayer.class);
    assertAnnotated(RecentStatusModePort.class, ApplicationLayer.class);
    assertAnnotated(BouncerDiscoveryConfigPort.class, ApplicationLayer.class);
    assertAnnotated(ChatAppearanceRuntimeConfigPort.class, ApplicationLayer.class);
    assertAnnotated(InviteAutoJoinConfigPort.class, ApplicationLayer.class);
    assertAnnotated(PreferredNickRuntimeConfigPort.class, ApplicationLayer.class);
    assertAnnotated(QuitMessageRuntimeConfigPort.class, ApplicationLayer.class);
    assertAnnotated(ConnectionRuntimeConfigPort.class, ApplicationLayer.class);
    assertAnnotated(CtcpReplyRuntimeConfigPort.class, ApplicationLayer.class);
    assertAnnotated(DiagnosticsRuntimeConfigPort.class, ApplicationLayer.class);
    assertAnnotated(EmbedLoadPolicyConfigPort.class, ApplicationLayer.class);
    assertAnnotated(FilterSettingsConfigPort.class, ApplicationLayer.class);
    assertAnnotated(IgnoreRulesConfigPort.class, ApplicationLayer.class);
    assertAnnotated(InterceptorConfigPort.class, ApplicationLayer.class);
    assertAnnotated(Ircv3StsPolicyConfigPort.class, ApplicationLayer.class);
    assertAnnotated(IrcSessionRuntimeConfigPort.class, ApplicationLayer.class);
    assertAnnotated(MonitorRosterConfigPort.class, ApplicationLayer.class);
    assertAnnotated(NickColorOverridesConfigPort.class, ApplicationLayer.class);
    assertAnnotated(RuntimeConfigPathPort.class, ApplicationLayer.class);
    assertAnnotated(ServerAutoConnectRuntimeConfigPort.class, ApplicationLayer.class);
    assertAnnotated(ServerTreeAppearanceRuntimeConfigPort.class, ApplicationLayer.class);
    assertAnnotated(ServerTreeBuiltInVisibilityConfigPort.class, ApplicationLayer.class);
    assertAnnotated(ServerTreeChannelStateConfigPort.class, ApplicationLayer.class);
    assertAnnotated(ServerTreeLayoutConfigPort.class, ApplicationLayer.class);
    assertAnnotated(ServerTreeRuntimeConfigPort.class, ApplicationLayer.class);
    assertAnnotated(ApplicationRootVisibilityConfigPort.class, ApplicationLayer.class);
    assertAnnotated(DockLayoutRuntimeConfigPort.class, ApplicationLayer.class);
    assertAnnotated(SelectedTargetRuntimeConfigPort.class, ApplicationLayer.class);
    assertAnnotated(ThemeAppearanceRuntimeConfigPort.class, ApplicationLayer.class);
    assertAnnotated(TrayCloseHintRuntimeConfigPort.class, ApplicationLayer.class);
    assertAnnotated(UiSettingsRuntimeConfigPort.class, ApplicationLayer.class);
    assertAnnotated(UserCommandAliasesConfigPort.class, ApplicationLayer.class);
    assertAnnotated(RuntimeConfigStore.class, InfrastructureLayer.class);
    assertAnnotated(ServerRegistry.class, ApplicationLayer.class);
    assertAnnotated(ServerCatalog.class, ApplicationLayer.class);
    assertAnnotated(EphemeralServerRegistry.class, ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.config.plugins.InstalledPluginServices", ApplicationLayer.class);
    assertAnnotated(NetProxyBootstrap.class, ApplicationLayer.class);
    assertAnnotated(NetHeartbeatBootstrap.class, ApplicationLayer.class);
    assertAnnotated(NetTlsBootstrap.class, ApplicationLayer.class);
    assertAnnotated(ServerProxyResolver.class, ApplicationLayer.class);
    assertAnnotated(BouncerConnectionPort.class, ApplicationLayer.class);
    assertAnnotated(BouncerAutoConnectStore.class, ApplicationLayer.class);
    assertAnnotated(AbstractBouncerAutoConnectStore.class, ApplicationLayer.class);
    assertAnnotated(BouncerDiscoveryEventPort.class, ApplicationLayer.class);
    assertAnnotated(BouncerBackendRegistry.class, ApplicationLayer.class);
    assertAnnotated(BouncerDiscoveryEventDispatcher.class, ApplicationLayer.class);
    assertAnnotated(BouncerNetworkDiscoveryOrchestrator.class, ApplicationLayer.class);
    assertAnnotated(GenericBouncerAutoConnectStore.class, ApplicationLayer.class);
    assertAnnotated(GenericBouncerEphemeralNetworkImporter.class, ApplicationLayer.class);
    assertAnnotated(CommandParser.class, ApplicationLayer.class);
    assertAnnotated(FilterCommandParser.class, ApplicationLayer.class);
    assertAnnotated(BackendNamedCommandParser.class, ApplicationLayer.class);
    assertAnnotated(UserCommandAliasEngine.class, ApplicationLayer.class);
    assertAnnotated(UserCommandAliasesPort.class, ApplicationLayer.class);
    assertAnnotated(UserCommandAliasesBus.class, ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.commands.QuasselBackendNamedCommandExecutor",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.backend.BackendNamedOutboundCommandRouter",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.backend.BackendUploadCommandRegistry",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.backend.BackendExtensionCatalog",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.ChannelModeOutboundCommandRegistrar",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.HistoryMutationOutboundCommandRegistrar",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.IdentityMessagingOutboundCommandRegistrar",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.IgnoreCtcpOutboundCommandRegistrar",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.LifecycleBackendOutboundCommandRegistrar",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.UnknownOutboundCommandRegistrar",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.backend.OutboundBackendFeatureRegistry",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.backend.OutboundBackendCapabilityPolicy",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.support.CommandTargetPolicy", ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.backend.MessageMutationOutboundCommandsRouter",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.dispatch.DefaultOutboundCommandDispatcher",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.dispatch.OutboundCommandRegistry",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.dispatch.ObservedOutboundCommandDispatcher",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.backend.MatrixOutboundCommandService",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.backend.MatrixOutboundCommandSupport",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.chathistory.OutboundChatHistoryCommandService",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.chathistory.OutboundChatHistoryRequestSupport",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.identity.AwayCommandSupport", ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.identity.NickCommandSupport", ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.support.OutboundCommandAvailabilitySupport",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.support.OutboundConnectionStatusSupport",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.OutboundConnectionLifecycleCommandService",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.OutboundCtcpWhoisCommandService",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.dcc.DccCommandSupport", ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.dcc.DccChatSessionSupport", ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.dcc.DccFileTransferIoSupport", ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.dcc.DccOfferCommandSupport", ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.dcc.DccInboundOfferSupport", ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.dcc.OutboundDccCommandService", ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.help.OutboundHelpCommandService",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.ignore.IgnoreCommandParsingSupport",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.ignore.IgnoreHardCommandSupport",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.ignore.IgnoreListRenderingSupport",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.ignore.IgnoreSoftCommandSupport",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.ignore.OutboundIgnoreCommandService",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.invite.PendingInviteCommandSupport",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.channel.PartCommandSupport", ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.invite.OutboundInviteCommandService",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.channel.OutboundJoinPartCommandService",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.mutation.OutboundMessageMutationCommandService",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.mutation.OutboundMessageMutationSendSupport",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.messaging.OutboundMessagingCommandService",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.messaging.OutboundMultilineMessageSupport",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.channel.OutboundModeCommandService",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.monitor.OutboundMonitorCommandSupport",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.monitor.OutboundMonitorCommandService",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.channel.OutboundTargetMembershipCommandSupport",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.channel.OutboundNamesWhoListCommandService",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.identity.OutboundNickAwayCommandService",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.support.OutboundRawLineCorrelationService",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.support.OutboundRawCommandSupport",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.readmarker.OutboundReadMarkerCommandService",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.messaging.OutboundSayQuoteCommandService",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.channel.OutboundTopicKickCommandService",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.upload.OutboundUploadCommandService",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.backend.QuasselOutboundCommandService",
        ApplicationLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.app.outbound.backend.QuasselOutboundCommandSupport",
        ApplicationLayer.class);
    assertAnnotated(OutboundCommandDispatcher.class, ApplicationLayer.class);
    assertAnnotated(OutboundCommandRegistrar.class, ApplicationLayer.class);
    assertAnnotated(PerformOnConnectService.class, ApplicationLayer.class);
    assertAnnotated(IrcHeartbeatMaintenanceService.class, ApplicationLayer.class);
    assertAnnotated(SojuAutoConnectStore.class, ApplicationLayer.class);
    assertAnnotated(SojuEphemeralNetworkImporter.class, ApplicationLayer.class);
    assertAnnotated(ZncAutoConnectStore.class, ApplicationLayer.class);
    assertAnnotated(ZncEphemeralNetworkImporter.class, ApplicationLayer.class);
    assertAnnotated(UserInfoEnrichmentService.class, ApplicationLayer.class);
    assertAnnotated(UserInfoEnrichmentPlanner.class, ApplicationLayer.class);
    assertAnnotated(UserListPort.class, ApplicationLayer.class);
    assertAnnotated(UserhostQueryService.class, ApplicationLayer.class);
    assertAnnotated(JfrSnapshotSummarizer.class, ApplicationLayer.class);
    assertAnnotated(MonitorListService.class, ApplicationLayer.class);
    assertAnnotated(MonitorIsonFallbackService.class, ApplicationLayer.class);
    assertAnnotated(MonitorSyncService.class, ApplicationLayer.class);
    assertAnnotated(NotificationSoundPort.class, ApplicationLayer.class);
    assertAnnotated(NotificationSoundService.class, ApplicationLayer.class);
    assertAnnotated(NotificationSoundSettingsBus.class, ApplicationLayer.class);
    assertAnnotated(PushyNotificationPort.class, ApplicationLayer.class);
    assertAnnotated(PushyNotificationService.class, ApplicationLayer.class);
    assertAnnotated(PushySettingsBus.class, ApplicationLayer.class);
    assertAnnotated(InterceptorStore.class, ApplicationLayer.class);
    assertAnnotated(IrcEventNotificationService.class, ApplicationLayer.class);
    assertAnnotated(NotificationRuleMatcher.class, ApplicationLayer.class);
    assertAnnotated(IrcEventNotificationRulesBus.class, ApplicationLayer.class);
    assertAnnotated(DccTransferStore.class, ApplicationLayer.class);
    assertAnnotated(AwayStatusStore.class, ApplicationLayer.class);
    assertAnnotated(IgnoreListService.class, ApplicationLayer.class);
    assertAnnotated(IgnoreStatusService.class, ApplicationLayer.class);
    assertAnnotated(InboundIgnorePolicy.class, ApplicationLayer.class);

    assertAnnotated(SwingUiEventAdapter.class, InterfaceLayer.class);
    assertAnnotated(SwingUiPort.class, InterfaceLayer.class);
    assertAnnotatedByName("cafe.woden.ircclient.ui.chat.ChatDockable", InterfaceLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.ui.input.CommandHistoryStore", InterfaceLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.ui.userlist.NickContextMenuFactory", InterfaceLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.ui.userlist.UserListDockable", InterfaceLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.ui.servertree.ServerTreeDockable", InterfaceLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.ui.chat.embed.LinkPreviewResolverConfig", InterfaceLayer.class);
    assertAnnotated(BackendRoutingIrcClientService.class, InfrastructureLayer.class);
    assertAnnotated(BouncerIrcConnectionPortAdapter.class, InfrastructureLayer.class);
    assertAnnotated(IrcConnectionLifecyclePortAdapter.class, InfrastructureLayer.class);
    assertAnnotated(IrcCurrentNickPortAdapter.class, InfrastructureLayer.class);
    assertAnnotated(IrcEchoCapabilityPortAdapter.class, InfrastructureLayer.class);
    assertAnnotated(IrcLagProbePortAdapter.class, InfrastructureLayer.class);
    assertAnnotated(IrcMediatorInteractionPortAdapter.class, InfrastructureLayer.class);
    assertAnnotated(IrcNegotiatedFeaturePortAdapter.class, InfrastructureLayer.class);
    assertAnnotated(IrcReadMarkerPortAdapter.class, InfrastructureLayer.class);
    assertAnnotated(IrcShutdownPortAdapter.class, InfrastructureLayer.class);
    assertAnnotated(IrcTargetMembershipPortAdapter.class, InfrastructureLayer.class);
    assertAnnotated(IrcTypingPortAdapter.class, InfrastructureLayer.class);
    assertAnnotated(Ircv3StsPolicyService.class, InfrastructureLayer.class);
    assertAnnotated(NoOpPlaybackCursorProvider.class, InfrastructureLayer.class);
    assertAnnotated(PircbotxBotFactory.class, InfrastructureLayer.class);
    assertAnnotated(PircbotxInputParserHookInstaller.class, InfrastructureLayer.class);
    assertAnnotated(PlaybackCursorProviderConfig.class, InfrastructureLayer.class);
    assertAnnotated(ChatHistoryTranscriptPort.class, InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.irc.pircbotx.client.PircbotxConnectionTimersRx",
        InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.irc.playback.ZncPlaybackCaptureLifecycle", InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.config.execution.ExecutorConfig", InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.config.properties.ConfigPropertyKeys", InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.config.properties.FilterRuleProperties", InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.config.properties.FilterScopeOverrideProperties",
        InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.config.properties.IgnoreProperties", InfrastructureLayer.class);
    assertAnnotatedByName("cafe.woden.ircclient.config.IrcProperties", InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.config.properties.LogProperties", InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.config.properties.PushyProperties", InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.config.properties.SojuProperties", InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.config.properties.UiProperties", InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.config.properties.ZncProperties", InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.logging.internal.ChatLogDatabaseConfig", InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.logging.internal.ChatLogMaintenanceConfig",
        InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.logging.internal.ChatLogPlaybackCursorProvider",
        InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.logging.internal.ChatLogWriterConfig", InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.logging.internal.LogLineFactory", InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.logging.internal.LoggingTargetLogMaintenancePortAdapter",
        InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.logging.internal.LoggingUiPortConfig", InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.logging.channelmeta.ChannelMetadataDatabaseConfig",
        InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.logging.channelmeta.ChannelMetadataStore", InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.logging.internal.history.ChatHistoryBatchBus",
        InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.logging.internal.history.ChatHistoryIngestBus",
        InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.logging.internal.history.ChatHistoryIngestorConfig",
        InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.logging.internal.history.ChatHistoryServiceConfig",
        InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.logging.internal.history.DbChatHistoryIngestor",
        InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.logging.internal.history.LoggingAppHistoryPortsAdapter",
        InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.logging.internal.history.RemoteOnlyChatHistoryService",
        InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.logging.internal.history.ZncPlaybackBus", InfrastructureLayer.class);
    assertAnnotatedByName(
        "cafe.woden.ircclient.logging.internal.viewer.ChatLogViewerServiceConfig",
        InfrastructureLayer.class);
    assertAnnotated(PircbotxIrcClientService.class, InfrastructureLayer.class);
    assertAnnotated(MatrixIrcClientService.class, InfrastructureLayer.class);
    assertAnnotated(QuasselCoreIrcClientService.class, InfrastructureLayer.class);

    assertTrue(UiEventPort.class.isInterface(), "UiEventPort should remain an interface");
    assertTrue(UiPort.class.isInterface(), "UiPort should remain an interface");
    assertTrue(UiPromptPort.class.isInterface(), "UiPromptPort should remain an interface");
    assertTrue(
        MediatorControlPort.class.isInterface(), "MediatorControlPort should remain an interface");
    assertTrue(ActiveTargetPort.class.isInterface(), "ActiveTargetPort should remain an interface");
    assertTrue(IrcClientService.class.isInterface(), "IrcClientService should remain an interface");
    assertTrue(
        TrayNotificationsPort.class.isInterface(),
        "TrayNotificationsPort should remain an interface");
    assertTrue(UiSettingsPort.class.isInterface(), "UiSettingsPort should remain an interface");
    assertTrue(
        MonitorFallbackPort.class.isInterface(), "MonitorFallbackPort should remain an interface");
    assertTrue(
        MonitorRosterPort.class.isInterface(), "MonitorRosterPort should remain an interface");
    assertTrue(
        IrcConnectionLifecyclePort.class.isInterface(),
        "IrcConnectionLifecyclePort should remain an interface");
    assertTrue(
        IrcCurrentNickPort.class.isInterface(), "IrcCurrentNickPort should remain an interface");
    assertTrue(
        IrcEchoCapabilityPort.class.isInterface(),
        "IrcEchoCapabilityPort should remain an interface");
    assertTrue(IrcLagProbePort.class.isInterface(), "IrcLagProbePort should remain an interface");
    assertTrue(
        IrcBackendRuntimeClientService.class.isInterface(),
        "IrcBackendRuntimeClientService should remain an interface");
    assertTrue(
        IrcMediatorInteractionPort.class.isInterface(),
        "IrcMediatorInteractionPort should remain an interface");
    assertTrue(
        IrcNegotiatedFeaturePort.class.isInterface(),
        "IrcNegotiatedFeaturePort should remain an interface");
    assertTrue(
        IrcReadMarkerPort.class.isInterface(), "IrcReadMarkerPort should remain an interface");
    assertTrue(IrcShutdownPort.class.isInterface(), "IrcShutdownPort should remain an interface");
    assertTrue(
        IrcTargetMembershipPort.class.isInterface(),
        "IrcTargetMembershipPort should remain an interface");
    assertTrue(IrcTypingPort.class.isInterface(), "IrcTypingPort should remain an interface");
    assertTrue(
        ChatHistoryIngestionPort.class.isInterface(),
        "ChatHistoryIngestionPort should remain an interface");
    assertTrue(
        LocalFilterCommandHandler.class.isInterface(),
        "LocalFilterCommandHandler should remain an interface");
    assertTrue(
        SemanticUploadCommandHandler.class.isInterface(),
        "SemanticUploadCommandHandler should remain an interface");
    assertTrue(
        InterceptorIngestPort.class.isInterface(),
        "InterceptorIngestPort should remain an interface");
    assertTrue(
        IrcEventNotifierPort.class.isInterface(),
        "IrcEventNotifierPort should remain an interface");
    assertTrue(
        NotificationRuleMatcherPort.class.isInterface(),
        "NotificationRuleMatcherPort should remain an interface");
    assertTrue(
        InboundIgnorePolicyPort.class.isInterface(),
        "InboundIgnorePolicyPort should remain an interface");
    assertTrue(
        IgnoreListQueryPort.class.isInterface(), "IgnoreListQueryPort should remain an interface");
    assertTrue(
        IgnoreListCommandPort.class.isInterface(),
        "IgnoreListCommandPort should remain an interface");
    assertTrue(AwayRoutingPort.class.isInterface(), "AwayRoutingPort should remain an interface");
    assertTrue(CtcpRoutingPort.class.isInterface(), "CtcpRoutingPort should remain an interface");
    assertTrue(
        ChatHistoryRequestRoutingPort.class.isInterface(),
        "ChatHistoryRequestRoutingPort should remain an interface");
    assertTrue(JoinRoutingPort.class.isInterface(), "JoinRoutingPort should remain an interface");
    assertTrue(
        LabeledResponseRoutingPort.class.isInterface(),
        "LabeledResponseRoutingPort should remain an interface");
    assertTrue(ModeRoutingPort.class.isInterface(), "ModeRoutingPort should remain an interface");
    assertTrue(
        PendingEchoMessagePort.class.isInterface(),
        "PendingEchoMessagePort should remain an interface");
    assertTrue(
        PendingInvitePort.class.isInterface(), "PendingInvitePort should remain an interface");
    assertTrue(WhoisRoutingPort.class.isInterface(), "WhoisRoutingPort should remain an interface");
    assertTrue(
        ChannelFlagModeStatePort.class.isInterface(),
        "ChannelFlagModeStatePort should remain an interface");
    assertTrue(
        RecentStatusModePort.class.isInterface(),
        "RecentStatusModePort should remain an interface");
    assertTrue(
        InviteAutoJoinConfigPort.class.isInterface(),
        "InviteAutoJoinConfigPort should remain an interface");
    assertTrue(
        PreferredNickRuntimeConfigPort.class.isInterface(),
        "PreferredNickRuntimeConfigPort should remain an interface");
    assertTrue(
        QuitMessageRuntimeConfigPort.class.isInterface(),
        "QuitMessageRuntimeConfigPort should remain an interface");
    assertTrue(
        ConnectionRuntimeConfigPort.class.isInterface(),
        "ConnectionRuntimeConfigPort should remain an interface");
    assertTrue(
        BouncerConnectionPort.class.isInterface(),
        "BouncerConnectionPort should remain an interface");
    assertTrue(
        BouncerDiscoveryEventPort.class.isInterface(),
        "BouncerDiscoveryEventPort should remain an interface");
    assertTrue(
        IrcHeartbeatMaintenanceService.class.isInterface(),
        "IrcHeartbeatMaintenanceService should remain an interface");
  }

  @Test
  void valueObjectMarkersArePresentOnSharedMessageTypes() {
    assertAnnotated(TargetRef.class, ValueObject.class);
    assertAnnotated(ChatHistoryEntry.class, ValueObject.class);
    assertAnnotated(ServerIrcEvent.class, ValueObject.class);
    assertAnnotated(LogLine.class, ValueObject.class);
    assertAnnotated(RuntimeDiagnosticEvent.class, ValueObject.class);
    assertAnnotated(PresenceEvent.class, ValueObject.class);
    assertAnnotated(PrivateMessageRequest.class, ValueObject.class);
    assertAnnotated(UiSettingsSnapshot.class, ValueObject.class);
    assertAnnotated(BackendEditorProfileSpec.class, ValueObject.class);
    assertAnnotated(QuasselNetworkManagerAction.class, ValueObject.class);
    assertAnnotated(UserActionRequest.class, ValueObject.class);
    assertAnnotated(IrcEventNotificationRule.class, ValueObject.class);
    assertAnnotated(NotificationRule.class, ValueObject.class);
    assertAnnotated(NotificationRuleMatch.class, ValueObject.class);
    assertAnnotated(UserCommandAlias.class, ValueObject.class);
    assertAnnotated(InterceptorDefinition.class, ValueObject.class);
    assertAnnotated(InterceptorRule.class, ValueObject.class);
    assertAnnotated(InterceptorHit.class, ValueObject.class);
    assertAnnotated(RegexSpec.class, ValueObject.class);
    assertAnnotated(FilterScopeOverride.class, ValueObject.class);
    assertAnnotated(ModeVocabulary.class, ValueObject.class);
    assertAnnotated(InstalledPluginProblem.class, ValueObject.class);
    assertAnnotated(ChatHistoryIngestResult.class, ValueObject.class);
    assertAnnotated(LoadOlderResult.class, ValueObject.class);
    assertAnnotated(LogCursor.class, ValueObject.class);
    assertAnnotated(ChatLogViewerQuery.class, ValueObject.class);
    assertAnnotated(ChatLogViewerResult.class, ValueObject.class);
    assertAnnotated(ChatLogViewerRow.class, ValueObject.class);
  }

  @Test
  void sharedModelPackageRemainsDomainLayerAnnotated() {
    assertPackageAnnotated(TargetRef.class.getPackage(), DomainLayer.class);
  }

  @Test
  void componentEntryPointsInExtractedModulesRemainApplicationLayerAnnotated() {
    assertComponentPackageAnnotated("cafe.woden.ircclient.perform", ApplicationLayer.class);
    assertComponentPackageAnnotated("cafe.woden.ircclient.diagnostics", ApplicationLayer.class);
    assertComponentPackageAnnotated("cafe.woden.ircclient.monitor", ApplicationLayer.class);
    assertComponentPackageAnnotated("cafe.woden.ircclient.interceptors", ApplicationLayer.class);
    assertComponentPackageAnnotated("cafe.woden.ircclient.notifications", ApplicationLayer.class);
    assertComponentPackageAnnotated("cafe.woden.ircclient.dcc", ApplicationLayer.class);
    assertComponentPackageAnnotated("cafe.woden.ircclient.ignore", ApplicationLayer.class);
    assertComponentPackageAnnotated("cafe.woden.ircclient.state", ApplicationLayer.class);
    assertComponentPackageAnnotated("cafe.woden.ircclient.util", ApplicationLayer.class);
  }

  @Test
  void componentEntryPointsInUiSettingsRemainInterfaceLayerAnnotated() {
    assertComponentPackageAnnotated("cafe.woden.ircclient.ui.settings", InterfaceLayer.class);
  }

  @Test
  void componentEntryPointsInUiFilterRemainInterfaceLayerAnnotated() {
    assertComponentPackageAnnotated("cafe.woden.ircclient.ui.filter", InterfaceLayer.class);
  }

  @Test
  void componentEntryPointsInUiBusRemainInterfaceLayerAnnotated() {
    assertComponentPackageAnnotated("cafe.woden.ircclient.ui.bus", InterfaceLayer.class);
  }

  @Test
  void componentEntryPointsInUiControlsRemainInterfaceLayerAnnotated() {
    assertComponentPackageAnnotated("cafe.woden.ircclient.ui.controls", InterfaceLayer.class);
  }

  @Test
  void componentEntryPointsInUiUserlistRemainInterfaceLayerAnnotated() {
    assertComponentPackageAnnotated("cafe.woden.ircclient.ui.userlist", InterfaceLayer.class);
  }

  @Test
  void componentEntryPointsInUiSupportPackagesRemainInterfaceLayerAnnotated() {
    assertComponentPackageAnnotated("cafe.woden.ircclient.ui.adapter", InterfaceLayer.class);
    assertComponentPackageAnnotated("cafe.woden.ircclient.ui.backend", InterfaceLayer.class);
    assertComponentPackageAnnotated("cafe.woden.ircclient.ui.browser", InterfaceLayer.class);
    assertComponentPackageAnnotated("cafe.woden.ircclient.ui.coordinator", InterfaceLayer.class);
    assertComponentPackageAnnotated("cafe.woden.ircclient.ui.ignore", InterfaceLayer.class);
    assertComponentPackageAnnotated("cafe.woden.ircclient.ui.input", InterfaceLayer.class);
    assertComponentPackageAnnotated("cafe.woden.ircclient.ui.nickcolors", InterfaceLayer.class);
    assertComponentPackageAnnotated("cafe.woden.ircclient.ui.servers", InterfaceLayer.class);
  }

  @Test
  void componentEntryPointsInUiShellRemainInterfaceLayerAnnotated() {
    assertComponentPackageAnnotated("cafe.woden.ircclient.ui.shell", InterfaceLayer.class);
  }

  @Test
  void componentEntryPointsInUiTrayRemainInterfaceLayerAnnotated() {
    assertComponentPackageAnnotated("cafe.woden.ircclient.ui.tray", InterfaceLayer.class);
    assertComponentPackageAnnotated("cafe.woden.ircclient.ui.tray.dbus", InterfaceLayer.class);
  }

  @Test
  void componentEntryPointsInUiTerminalRemainInterfaceLayerAnnotated() {
    assertComponentPackageAnnotated("cafe.woden.ircclient.ui.terminal", InterfaceLayer.class);
  }

  @Test
  void componentEntryPointsInUiChatRemainInterfaceLayerAnnotated() {
    assertComponentPackageAnnotated("cafe.woden.ircclient.ui.chat", InterfaceLayer.class);
  }

  private static void assertComponentPackageAnnotated(
      String basePackage, Class<? extends Annotation> marker) {
    ClassPathScanningCandidateComponentProvider scanner =
        new ClassPathScanningCandidateComponentProvider(false);
    scanner.addIncludeFilter(new AnnotationTypeFilter(Component.class));
    var candidates = scanner.findCandidateComponents(basePackage);
    assertTrue(!candidates.isEmpty(), "Expected at least one @Component in " + basePackage);
    for (BeanDefinition candidate : candidates) {
      String className = candidate.getBeanClassName();
      if (className == null || className.isBlank()) {
        fail("Missing bean class name for candidate in " + basePackage);
      }
      try {
        Class<?> type = Class.forName(className);
        if (!isMainSourceType(type)) {
          continue;
        }
        assertAnnotated(type, marker);
      } catch (ClassNotFoundException e) {
        fail("Could not load component class " + className, e);
      }
    }
  }

  private static void assertAnnotatedByName(String className, Class<? extends Annotation> marker) {
    try {
      Class<?> type = Class.forName(className);
      assertAnnotated(type, marker);
    } catch (ClassNotFoundException e) {
      fail("Could not load class " + className, e);
    }
  }

  private static void assertAnnotated(Class<?> type, Class<? extends Annotation> marker) {
    assertTrue(
        type.isAnnotationPresent(marker),
        () -> type.getName() + " must be annotated with @" + marker.getSimpleName());
  }

  private static void assertPackageAnnotated(
      Package typePackage, Class<? extends Annotation> marker) {
    assertTrue(
        typePackage.isAnnotationPresent(marker),
        () -> typePackage.getName() + " must be annotated with @" + marker.getSimpleName());
  }

  private static boolean isMainSourceType(Class<?> type) {
    var codeSource = type.getProtectionDomain().getCodeSource();
    if (codeSource == null || codeSource.getLocation() == null) {
      return true;
    }
    return !codeSource.getLocation().getPath().contains("/test/");
  }
}

package cafe.woden.ircclient.app.core;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.app.core.mode.InboundModeEventHandler;
import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.state.api.AwayRoutingPort;
import cafe.woden.ircclient.state.api.ChatHistoryRequestRoutingPort;
import cafe.woden.ircclient.state.api.CtcpRoutingPort;
import cafe.woden.ircclient.state.api.JoinRoutingPort;
import cafe.woden.ircclient.state.api.LabeledResponseRoutingPort;
import cafe.woden.ircclient.state.api.ModeRoutingPort;
import cafe.woden.ircclient.state.api.PendingInvitePort;
import cafe.woden.ircclient.state.api.ServerIsupportStatePort;
import cafe.woden.ircclient.state.api.WhoisRoutingPort;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class MediatorConnectivityLifecycleOrchestratorTest {

  private static final Instant AT = Instant.parse("2026-04-01T21:10:00Z");

  private final TargetCoordinator targetCoordinator = mock(TargetCoordinator.class);
  private final MediatorPendingEchoFailureHandler pendingEchoFailures =
      mock(MediatorPendingEchoFailureHandler.class);
  private final MediatorAlertNotificationHandler alerts =
      mock(MediatorAlertNotificationHandler.class);
  private final MediatorConnectivityLifecycleOrchestrator orchestrator =
      new MediatorConnectivityLifecycleOrchestrator(
          mock(UiPort.class),
          mock(ConnectionCoordinator.class),
          targetCoordinator,
          mock(WhoisRoutingPort.class),
          mock(CtcpRoutingPort.class),
          mock(ModeRoutingPort.class),
          mock(AwayRoutingPort.class),
          mock(ChatHistoryRequestRoutingPort.class),
          mock(JoinRoutingPort.class),
          mock(LabeledResponseRoutingPort.class),
          mock(PendingInvitePort.class),
          mock(ServerIsupportStatePort.class),
          mock(InboundModeEventHandler.class),
          pendingEchoFailures,
          alerts);

  @Test
  void aDisconnectFailsPendingEchoesFirstAndClearsNetsplitDebounceLast() {
    orchestrator.handleConnectivityLifecycleEvent(
        "libera", new IrcEvent.Disconnected(AT, "ping timeout"));

    var order = inOrder(pendingEchoFailures, targetCoordinator, alerts);
    order
        .verify(pendingEchoFailures)
        .failPendingEchoesForServer("libera", "disconnected before echo");
    order.verify(targetCoordinator).onServerDisconnected("libera");
    order.verify(alerts).clearNetsplitDebounceForServer("libera");
  }

  @Test
  void aReconnectAttemptLeavesPendingEchoesAndNetsplitDebounceAlone() {
    orchestrator.handleConnectivityLifecycleEvent(
        "libera", new IrcEvent.Reconnecting(AT, 1, 5_000, "ping timeout"));

    verifyNoInteractions(pendingEchoFailures, alerts);
  }
}

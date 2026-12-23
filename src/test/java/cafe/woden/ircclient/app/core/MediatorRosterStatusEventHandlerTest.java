package cafe.woden.ircclient.app.core;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.irc.IrcEvent;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class MediatorRosterStatusEventHandlerTest {

  private static final Instant AT = Instant.parse("2026-04-01T21:10:00Z");

  private final UiPort ui = mock(UiPort.class);
  private final TargetCoordinator targetCoordinator = mock(TargetCoordinator.class);
  private final MediatorTargetUiSupport targetUiSupport = mock(MediatorTargetUiSupport.class);
  private final MediatorRosterStatusEventHandler handler =
      new MediatorRosterStatusEventHandler(ui, targetCoordinator, targetUiSupport);

  @Test
  void monitorOnlineMarksEachPrivateMessagePeerOnline() {
    handler.handleMonitorOnlineObserved(
        "libera", new IrcEvent.MonitorOnlineObserved(AT, List.of("alice", "bob")));

    verify(targetUiSupport).markPrivateMessagePeerOnline("libera", "alice");
    verify(targetUiSupport).markPrivateMessagePeerOnline("libera", "bob");
  }

  @Test
  void monitorOfflineMarksEachPrivateMessagePeerOffline() {
    handler.handleMonitorOfflineObserved(
        "libera", new IrcEvent.MonitorOfflineObserved(AT, List.of("alice")));

    verify(targetUiSupport).markPrivateMessagePeerOffline("libera", "alice");
  }

  @Test
  void anEmptyMonitorUpdateMarksNobody() {
    handler.handleMonitorOnlineObserved(
        "libera", new IrcEvent.MonitorOnlineObserved(AT, List.of()));

    verifyNoInteractions(targetUiSupport);
  }
}

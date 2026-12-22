package cafe.woden.ircclient.app.core;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import cafe.woden.ircclient.app.api.UiPort;
import org.junit.jupiter.api.Test;

class MediatorTargetUiSupportTest {

  private final TargetCoordinator targetCoordinator = mock(TargetCoordinator.class);
  private final MediatorTargetUiSupport support =
      new MediatorTargetUiSupport(
          mock(UiPort.class),
          targetCoordinator,
          mock(MediatorInboundEventPreparationService.class));

  @Test
  void channelActivityIsReportedWithTrimmedNames() {
    support.observeChannelActivity(" libera ", " #ircafe ");

    verify(targetCoordinator).onChannelActivityObserved("libera", "#ircafe");
  }

  @Test
  void activityOutsideAChannelIsIgnored() {
    support.observeChannelActivity("libera", "alice");
    support.observeChannelActivity("libera", "");
    support.observeChannelActivity(null, "#ircafe");

    verifyNoInteractions(targetCoordinator);
  }
}

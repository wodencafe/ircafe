package cafe.woden.ircclient.ui.coordinator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.Ircv3ReadMarkerFeatureSupport;
import cafe.woden.ircclient.app.outbound.backend.OutboundBackendCapabilityPolicy;
import cafe.woden.ircclient.config.api.Ircv3CapabilityNameResolverPort;
import cafe.woden.ircclient.irc.adapter.IrcReadMarkerPortAdapter;
import cafe.woden.ircclient.irc.client.IrcClientService;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.chat.transcript.ChatTranscriptStore;
import io.reactivex.rxjava3.core.Completable;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class ChatReadMarkerCoordinatorTest {

  private static Ircv3ReadMarkerFeatureSupport readMarkerFeatureSupport(
      IrcClientService irc, OutboundBackendCapabilityPolicy backendCapabilityPolicy) {
    return new Ircv3ReadMarkerFeatureSupport(
        new IrcReadMarkerPortAdapter(irc),
        backendCapabilityPolicy,
        new Ircv3CapabilityNameResolverPort() {});
  }

  @Test
  void setFollowTailTransitionSendsReadMarkerWhenAvailable() {
    ChatTranscriptStore transcripts = mock(ChatTranscriptStore.class);
    IrcClientService irc = mock(IrcClientService.class);
    OutboundBackendCapabilityPolicy backendCapabilityPolicy =
        mock(OutboundBackendCapabilityPolicy.class);
    TargetRef target = new TargetRef("libera", "#ircafe");
    AtomicLong now = new AtomicLong(1_000L);

    when(backendCapabilityPolicy.supportsReadMarker("libera")).thenReturn(true);
    when(irc.sendReadMarker("libera", "#ircafe", Instant.ofEpochMilli(1_000L)))
        .thenReturn(Completable.complete());

    ChatReadMarkerCoordinator coordinator =
        new ChatReadMarkerCoordinator(
            transcripts,
            readMarkerFeatureSupport(irc, backendCapabilityPolicy),
            () -> target,
            offset -> {},
            () -> {},
            () -> false,
            now::get);

    coordinator.setFollowTail(false);
    coordinator.setFollowTail(true);

    verify(transcripts).updateReadMarker(target, 1_000L);
    verify(irc).sendReadMarker("libera", "#ircafe", Instant.ofEpochMilli(1_000L));
  }

  @Test
  void setFollowTailUsesCooldownToSuppressRapidRepeatMarkers() {
    ChatTranscriptStore transcripts = mock(ChatTranscriptStore.class);
    IrcClientService irc = mock(IrcClientService.class);
    OutboundBackendCapabilityPolicy backendCapabilityPolicy =
        mock(OutboundBackendCapabilityPolicy.class);
    TargetRef target = new TargetRef("libera", "#ircafe");
    AtomicLong now = new AtomicLong(1_000L);

    when(backendCapabilityPolicy.supportsReadMarker("libera")).thenReturn(true);
    when(irc.sendReadMarker(any(), any(), any())).thenReturn(Completable.complete());

    ChatReadMarkerCoordinator coordinator =
        new ChatReadMarkerCoordinator(
            transcripts,
            readMarkerFeatureSupport(irc, backendCapabilityPolicy),
            () -> target,
            offset -> {},
            () -> {},
            () -> false,
            now::get);

    coordinator.setFollowTail(false);
    coordinator.setFollowTail(true);

    now.set(2_000L);
    coordinator.setFollowTail(false);
    coordinator.setFollowTail(true);

    verify(irc, times(1)).sendReadMarker(any(), any(), any());
    verify(transcripts, times(1)).updateReadMarker(target, 1_000L);
  }

  @Test
  void applyReadMarkerViewStateWithUnreadJumpDisablesFollowTailAndScrolls() {
    ChatTranscriptStore transcripts = mock(ChatTranscriptStore.class);
    IrcClientService irc = mock(IrcClientService.class);
    OutboundBackendCapabilityPolicy backendCapabilityPolicy =
        mock(OutboundBackendCapabilityPolicy.class);
    TargetRef target = new TargetRef("libera", "#ircafe");
    AtomicInteger scrolledOffset = new AtomicInteger(-1);
    AtomicInteger scrollStateUpdates = new AtomicInteger();

    ChatReadMarkerCoordinator coordinator =
        new ChatReadMarkerCoordinator(
            transcripts,
            readMarkerFeatureSupport(irc, backendCapabilityPolicy),
            () -> target,
            scrolledOffset::set,
            scrollStateUpdates::incrementAndGet,
            () -> false,
            () -> 1_000L);

    coordinator.applyReadMarkerViewState(target, 42);

    assertFalse(coordinator.isFollowTail());
    assertEquals(42, scrolledOffset.get());
    assertEquals(1, scrollStateUpdates.get());
    verifyNoInteractions(transcripts, irc);
  }

  @Test
  void applyReadMarkerViewStateSendsMarkerWhenAtBottomAndNoUnreadJump() {
    ChatTranscriptStore transcripts = mock(ChatTranscriptStore.class);
    IrcClientService irc = mock(IrcClientService.class);
    OutboundBackendCapabilityPolicy backendCapabilityPolicy =
        mock(OutboundBackendCapabilityPolicy.class);
    TargetRef target = new TargetRef("libera", "#ircafe");
    AtomicLong now = new AtomicLong(1_000L);

    when(backendCapabilityPolicy.supportsReadMarker("libera")).thenReturn(true);
    when(irc.sendReadMarker("libera", "#ircafe", Instant.ofEpochMilli(1_000L)))
        .thenReturn(Completable.complete());

    ChatReadMarkerCoordinator coordinator =
        new ChatReadMarkerCoordinator(
            transcripts,
            readMarkerFeatureSupport(irc, backendCapabilityPolicy),
            () -> target,
            offset -> {},
            () -> {},
            () -> true,
            now::get);

    coordinator.applyReadMarkerViewState(target, -1);

    verify(transcripts).updateReadMarker(target, 1_000L);
    verify(irc).sendReadMarker("libera", "#ircafe", Instant.ofEpochMilli(1_000L));
  }

  @Test
  void applyReadMarkerViewStateIgnoresTargetsThatAreNotActive() {
    ChatTranscriptStore transcripts = mock(ChatTranscriptStore.class);
    IrcClientService irc = mock(IrcClientService.class);
    OutboundBackendCapabilityPolicy backendCapabilityPolicy =
        mock(OutboundBackendCapabilityPolicy.class);
    TargetRef active = new TargetRef("libera", "#ircafe");
    TargetRef other = new TargetRef("libera", "#other");

    ChatReadMarkerCoordinator coordinator =
        new ChatReadMarkerCoordinator(
            transcripts,
            readMarkerFeatureSupport(irc, backendCapabilityPolicy),
            () -> active,
            offset -> {},
            () -> {},
            () -> true,
            () -> 1_000L);

    coordinator.applyReadMarkerViewState(other, -1);

    verifyNoInteractions(transcripts, irc);
  }

  @Test
  void normalizeReadMarkerCapabilityClearsServerStateAndMarkerUi() {
    ChatTranscriptStore transcripts = mock(ChatTranscriptStore.class);
    IrcClientService irc = mock(IrcClientService.class);
    OutboundBackendCapabilityPolicy backendCapabilityPolicy =
        mock(OutboundBackendCapabilityPolicy.class);
    TargetRef target = new TargetRef("libera", "#ircafe");
    AtomicLong now = new AtomicLong(1_000L);

    when(backendCapabilityPolicy.supportsReadMarker("libera")).thenReturn(true);
    when(irc.sendReadMarker("libera", "#ircafe", Instant.ofEpochMilli(1_000L)))
        .thenReturn(Completable.complete());

    ChatReadMarkerCoordinator coordinator =
        new ChatReadMarkerCoordinator(
            transcripts,
            readMarkerFeatureSupport(irc, backendCapabilityPolicy),
            () -> target,
            offset -> {},
            () -> {},
            () -> false,
            now::get);

    coordinator.setFollowTail(false);
    coordinator.setFollowTail(true);

    coordinator.normalizeIrcv3CapabilityUiState("libera", "read-marker");

    coordinator.setFollowTail(false);
    coordinator.setFollowTail(true);

    verify(transcripts).clearReadMarkersForServer("libera");
    verify(irc, times(2)).sendReadMarker("libera", "#ircafe", Instant.ofEpochMilli(1_000L));
  }
}

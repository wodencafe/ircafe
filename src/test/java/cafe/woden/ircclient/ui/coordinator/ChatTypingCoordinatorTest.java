package cafe.woden.ircclient.ui.coordinator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.irc.adapter.IrcTypingPortAdapter;
import cafe.woden.ircclient.irc.client.IrcClientService;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.input.MessageInputPanel;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.subjects.CompletableSubject;
import java.lang.reflect.InvocationTargetException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class ChatTypingCoordinatorTest {

  @Test
  void showTypingIndicatorRepinsWhenBannerVisibilityChanges() throws Exception {
    MessageInputPanel inputPanel = mock(MessageInputPanel.class);
    IrcClientService irc = mock(IrcClientService.class);
    MessageActionCapabilityPolicy capabilityPolicy = mock(MessageActionCapabilityPolicy.class);
    TargetRef channel = new TargetRef("libera", "#ircafe");
    AtomicInteger armTailPinCalls = new AtomicInteger();
    AtomicInteger scrollToBottomCalls = new AtomicInteger();
    Map<TargetRef, String> drafts = new HashMap<>();

    when(inputPanel.showRemoteTypingIndicator("alice", "active")).thenReturn(true);

    ChatTypingCoordinator coordinator =
        new ChatTypingCoordinator(
            inputPanel,
            new IrcTypingPortAdapter(irc),
            capabilityPolicy,
            () -> channel,
            () -> true,
            armTailPinCalls::incrementAndGet,
            () -> false,
            scrollToBottomCalls::incrementAndGet,
            drafts);

    coordinator.showTypingIndicator(channel, "alice", "active");
    flushEdt();

    verify(inputPanel).showRemoteTypingIndicator("alice", "active");
    assertEquals(1, armTailPinCalls.get());
    assertEquals(1, scrollToBottomCalls.get());
  }

  @Test
  void showTypingIndicatorIgnoresNonActiveTargets() {
    MessageInputPanel inputPanel = mock(MessageInputPanel.class);
    IrcClientService irc = mock(IrcClientService.class);
    MessageActionCapabilityPolicy capabilityPolicy = mock(MessageActionCapabilityPolicy.class);
    TargetRef active = new TargetRef("libera", "#ircafe");
    Map<TargetRef, String> drafts = new HashMap<>();

    ChatTypingCoordinator coordinator =
        new ChatTypingCoordinator(
            inputPanel,
            new IrcTypingPortAdapter(irc),
            capabilityPolicy,
            () -> active,
            () -> true,
            () -> {},
            () -> false,
            () -> {},
            drafts);

    coordinator.showTypingIndicator(new TargetRef("libera", "#other"), "alice", "active");

    verify(inputPanel, never()).showRemoteTypingIndicator("alice", "active");
  }

  @Test
  void normalizeTypingCapabilityClearsRemoteIndicatorAndRefreshesAvailability() throws Exception {
    MessageInputPanel inputPanel = mock(MessageInputPanel.class);
    IrcClientService irc = mock(IrcClientService.class);
    MessageActionCapabilityPolicy capabilityPolicy = mock(MessageActionCapabilityPolicy.class);
    TargetRef channel = new TargetRef("libera", "#ircafe");
    AtomicInteger armTailPinCalls = new AtomicInteger();
    AtomicInteger scrollToBottomCalls = new AtomicInteger();
    Map<TargetRef, String> drafts = new HashMap<>();

    when(inputPanel.clearRemoteTypingIndicator()).thenReturn(true);
    when(irc.isTypingAvailable("libera")).thenReturn(true);

    ChatTypingCoordinator coordinator =
        new ChatTypingCoordinator(
            inputPanel,
            new IrcTypingPortAdapter(irc),
            capabilityPolicy,
            () -> channel,
            () -> true,
            armTailPinCalls::incrementAndGet,
            () -> false,
            scrollToBottomCalls::incrementAndGet,
            drafts);

    coordinator.normalizeIrcv3CapabilityUiState("libera", "typing");
    flushEdt();

    verify(inputPanel).clearRemoteTypingIndicator();
    verify(inputPanel).setTypingSignalAvailable(true);
    assertEquals(1, armTailPinCalls.get());
    assertEquals(1, scrollToBottomCalls.get());
  }

  @Test
  void normalizeDraftTypingCapabilityAlsoClearsRemoteIndicatorAndRefreshesAvailability()
      throws Exception {
    MessageInputPanel inputPanel = mock(MessageInputPanel.class);
    IrcClientService irc = mock(IrcClientService.class);
    MessageActionCapabilityPolicy capabilityPolicy = mock(MessageActionCapabilityPolicy.class);
    TargetRef channel = new TargetRef("libera", "#ircafe");
    AtomicInteger armTailPinCalls = new AtomicInteger();
    AtomicInteger scrollToBottomCalls = new AtomicInteger();
    Map<TargetRef, String> drafts = new HashMap<>();

    when(inputPanel.clearRemoteTypingIndicator()).thenReturn(true);
    when(irc.isTypingAvailable("libera")).thenReturn(true);

    ChatTypingCoordinator coordinator =
        new ChatTypingCoordinator(
            inputPanel,
            new IrcTypingPortAdapter(irc),
            capabilityPolicy,
            () -> channel,
            () -> true,
            armTailPinCalls::incrementAndGet,
            () -> false,
            scrollToBottomCalls::incrementAndGet,
            drafts);

    coordinator.normalizeIrcv3CapabilityUiState("libera", "draft/typing");
    flushEdt();

    verify(inputPanel).clearRemoteTypingIndicator();
    verify(inputPanel).setTypingSignalAvailable(true);
    assertEquals(1, armTailPinCalls.get());
    assertEquals(1, scrollToBottomCalls.get());
  }

  @Test
  void normalizeDraftCapabilitiesUpdatesStoredDraftsForServer() {
    MessageInputPanel inputPanel = mock(MessageInputPanel.class);
    IrcClientService irc = mock(IrcClientService.class);
    MessageActionCapabilityPolicy capabilityPolicy = mock(MessageActionCapabilityPolicy.class);
    TargetRef channel = new TargetRef("libera", "#ircafe");
    Map<TargetRef, String> drafts = new HashMap<>();
    String before = "/quote @draft/reply=abc PRIVMSG #ircafe :hello";
    drafts.put(channel, before);

    when(capabilityPolicy.canReply("libera")).thenReturn(false);
    when(capabilityPolicy.canReact("libera")).thenReturn(false);

    ChatTypingCoordinator coordinator =
        new ChatTypingCoordinator(
            inputPanel,
            new IrcTypingPortAdapter(irc),
            capabilityPolicy,
            () -> channel,
            () -> false,
            () -> {},
            () -> false,
            () -> {},
            drafts);

    coordinator.normalizeIrcv3CapabilityUiState("libera", "draft/reply");

    String expected = MessageInputPanel.normalizeIrcv3DraftForCapabilities(before, false, false);
    assertEquals(expected, drafts.get(channel));
    verify(inputPanel).normalizeIrcv3DraftForCapabilities(false, false);
  }

  @Test
  void normalizeReplyCapabilitiesUpdatesStoredDraftsForServer() {
    MessageInputPanel inputPanel = mock(MessageInputPanel.class);
    IrcClientService irc = mock(IrcClientService.class);
    MessageActionCapabilityPolicy capabilityPolicy = mock(MessageActionCapabilityPolicy.class);
    TargetRef channel = new TargetRef("libera", "#ircafe");
    Map<TargetRef, String> drafts = new HashMap<>();
    String before = "/quote @+reply=abc PRIVMSG #ircafe :hello";
    drafts.put(channel, before);

    when(capabilityPolicy.canReply("libera")).thenReturn(false);
    when(capabilityPolicy.canReact("libera")).thenReturn(false);

    ChatTypingCoordinator coordinator =
        new ChatTypingCoordinator(
            inputPanel,
            new IrcTypingPortAdapter(irc),
            capabilityPolicy,
            () -> channel,
            () -> false,
            () -> {},
            () -> false,
            () -> {},
            drafts);

    coordinator.normalizeIrcv3CapabilityUiState("libera", "reply");

    String expected = MessageInputPanel.normalizeIrcv3DraftForCapabilities(before, false, false);
    assertEquals(expected, drafts.get(channel));
    verify(inputPanel).normalizeIrcv3DraftForCapabilities(false, false);
  }

  @Test
  void normalizeMessageTagsCapabilityAlsoUpdatesStoredDraftsForServer() {
    MessageInputPanel inputPanel = mock(MessageInputPanel.class);
    IrcClientService irc = mock(IrcClientService.class);
    MessageActionCapabilityPolicy capabilityPolicy = mock(MessageActionCapabilityPolicy.class);
    TargetRef channel = new TargetRef("libera", "#ircafe");
    Map<TargetRef, String> drafts = new HashMap<>();
    String before = "/quote @draft/reply=abc PRIVMSG #ircafe :hello";
    drafts.put(channel, before);

    when(capabilityPolicy.canReply("libera")).thenReturn(false);
    when(capabilityPolicy.canReact("libera")).thenReturn(false);
    when(inputPanel.clearRemoteTypingIndicator()).thenReturn(false);

    ChatTypingCoordinator coordinator =
        new ChatTypingCoordinator(
            inputPanel,
            new IrcTypingPortAdapter(irc),
            capabilityPolicy,
            () -> channel,
            () -> false,
            () -> {},
            () -> false,
            () -> {},
            drafts);

    coordinator.normalizeIrcv3CapabilityUiState("libera", "message-tags");

    String expected = MessageInputPanel.normalizeIrcv3DraftForCapabilities(before, false, false);
    assertEquals(expected, drafts.get(channel));
    verify(inputPanel).normalizeIrcv3DraftForCapabilities(false, false);
    verify(inputPanel).clearRemoteTypingIndicator();
  }

  @Test
  void onLocalTypingStateChangedSendsNormalizedTypingWhenAvailable() {
    MessageInputPanel inputPanel = mock(MessageInputPanel.class);
    IrcClientService irc = mock(IrcClientService.class);
    MessageActionCapabilityPolicy capabilityPolicy = mock(MessageActionCapabilityPolicy.class);
    TargetRef channel = new TargetRef("libera", "#ircafe");
    Map<TargetRef, String> drafts = new HashMap<>();

    when(irc.isTypingAvailable("libera")).thenReturn(true);
    when(irc.sendTyping("libera", "#ircafe", "active")).thenReturn(Completable.complete());

    ChatTypingCoordinator coordinator =
        new ChatTypingCoordinator(
            inputPanel,
            new IrcTypingPortAdapter(irc),
            capabilityPolicy,
            () -> channel,
            () -> false,
            () -> {},
            () -> false,
            () -> {},
            drafts);

    coordinator.onLocalTypingStateChanged("composing");

    verify(inputPanel).setTypingSignalAvailable(true);
    verify(irc).sendTyping("libera", "#ircafe", "active");
    verify(inputPanel).onLocalTypingIndicatorSent("active");
  }

  @Test
  void delayedTypingSendOnlyAcknowledgesAfterCompletion() {
    MessageInputPanel inputPanel = mock(MessageInputPanel.class);
    IrcClientService irc = mock(IrcClientService.class);
    CompletableSubject send = CompletableSubject.create();
    when(irc.isTypingAvailable("libera")).thenReturn(true);
    when(irc.sendTyping("libera", "#ircafe", "active")).thenReturn(send);
    ChatTypingCoordinator coordinator = typingCoordinator(inputPanel, irc);

    coordinator.onLocalTypingStateChanged("active");
    verify(inputPanel, never()).onLocalTypingIndicatorSent("active");
    send.onComplete();
    verify(inputPanel).onLocalTypingIndicatorSent("active");
    verify(inputPanel, never()).onLocalTypingIndicatorFailed("active");
  }

  @Test
  void failedTypingSendClearsPendingSignalWithoutAcknowledgingSuccess() {
    MessageInputPanel inputPanel = mock(MessageInputPanel.class);
    IrcClientService irc = mock(IrcClientService.class);
    when(irc.isTypingAvailable("libera")).thenReturn(true);
    when(irc.sendTyping("libera", "#ircafe", "active"))
        .thenReturn(Completable.error(new IllegalStateException("disconnected")));
    ChatTypingCoordinator coordinator = typingCoordinator(inputPanel, irc);

    coordinator.onLocalTypingStateChanged("active");
    verify(inputPanel).onLocalTypingIndicatorFailed("active");
    verify(inputPanel, never()).onLocalTypingIndicatorSent("active");
  }

  @Test
  void onLocalTypingStateChangedDoesNotSendWhenUnavailable() {
    MessageInputPanel inputPanel = mock(MessageInputPanel.class);
    IrcClientService irc = mock(IrcClientService.class);
    MessageActionCapabilityPolicy capabilityPolicy = mock(MessageActionCapabilityPolicy.class);
    TargetRef channel = new TargetRef("libera", "#ircafe");
    Map<TargetRef, String> drafts = new HashMap<>();

    when(irc.isTypingAvailable("libera")).thenReturn(false);
    when(irc.typingAvailabilityReason("libera")).thenReturn("capability disabled");

    ChatTypingCoordinator coordinator =
        new ChatTypingCoordinator(
            inputPanel,
            new IrcTypingPortAdapter(irc),
            capabilityPolicy,
            () -> channel,
            () -> false,
            () -> {},
            () -> false,
            () -> {},
            drafts);

    coordinator.onLocalTypingStateChanged("active");

    verify(inputPanel).setTypingSignalAvailable(false);
    verify(irc, never()).sendTyping("libera", "#ircafe", "active");
    assertTrue(drafts.isEmpty());
  }

  private static ChatTypingCoordinator typingCoordinator(
      MessageInputPanel inputPanel, IrcClientService irc) {
    return new ChatTypingCoordinator(
        inputPanel,
        new IrcTypingPortAdapter(irc),
        mock(MessageActionCapabilityPolicy.class),
        () -> new TargetRef("libera", "#ircafe"),
        () -> false,
        () -> {},
        () -> false,
        () -> {},
        new HashMap<>());
  }

  private static void flushEdt() throws InvocationTargetException, InterruptedException {
    if (SwingUtilities.isEventDispatchThread()) {
      return;
    }
    SwingUtilities.invokeAndWait(() -> {});
  }
}

package cafe.woden.ircclient.ui.coordinator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.DraftTranslationPort;
import cafe.woden.ircclient.app.api.MessageTranslationRequestPort;
import cafe.woden.ircclient.app.api.MessageTranslationSettingsPort;
import cafe.woden.ircclient.app.translation.spi.MessageTranslationResult;
import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.config.api.InstalledPluginsPort;
import cafe.woden.ircclient.model.LogKind;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.chat.transcript.message.MessageTranslationSource;
import cafe.woden.ircclient.ui.input.MessageInputPanel;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;

class ChatTranslationCoordinatorTest {

  private static final TargetRef CHANNEL = new TargetRef("libera", "#ircafe");
  private static final String NO_TARGET = "chatDock.outboundTranslation.noTarget.message";
  private static final String EMPTY_DRAFT = "chatDock.outboundTranslation.emptyDraft.message";

  private final MessageInputPanel inputPanel = mock(MessageInputPanel.class);
  private final MessageTranslationRequestPort requests = mock(MessageTranslationRequestPort.class);
  private final MessageTranslationSettingsPort settingsPort =
      mock(MessageTranslationSettingsPort.class);
  private final DraftTranslationPort drafts = mock(DraftTranslationPort.class);
  private final ChatTranslationCoordinator.DraftDialog dialog =
      mock(ChatTranslationCoordinator.DraftDialog.class);

  @SuppressWarnings("unchecked")
  private final Consumer<TargetRef> beforeDraft = mock(Consumer.class);

  private final AtomicReference<TargetRef> target = new AtomicReference<>(CHANNEL);
  private final AtomicReference<MessageTranslationSource> source =
      new AtomicReference<>(
          new MessageTranslationSource("m1", LogKind.CHAT, "alice", "hola", 1_700_000_000_000L));
  private final List<String> notices = new ArrayList<>();

  @Test
  void messageActionNeedsAChatTargetAndEnabledSettings() {
    ChatTranslationCoordinator coordinator = coordinator(requests, drafts);
    when(settingsPort.get()).thenReturn(settings(true));
    assertTrue(coordinator.messageActionVisible());
    assertTrue(coordinator.messageActionEnabled());

    when(settingsPort.get()).thenReturn(settings(false));
    assertTrue(coordinator.messageActionVisible());
    assertFalse(coordinator.messageActionEnabled());

    when(settingsPort.get()).thenReturn(settings(true));
    target.set(TargetRef.notifications("libera"));
    assertFalse(coordinator.messageActionVisible());
    assertFalse(coordinator.messageActionEnabled());

    target.set(null);
    assertFalse(coordinator.messageActionVisible());
  }

  @Test
  void messageActionIsDisabledWithoutARequestPort() {
    when(settingsPort.get()).thenReturn(settings(true));
    ChatTranslationCoordinator coordinator = coordinator(null, drafts);

    assertFalse(coordinator.messageActionEnabled());
    coordinator.requestMessageTranslation("m1", "en");
  }

  @Test
  void languageChoicesShowNameAndCode() {
    when(settingsPort.get()).thenReturn(settings(true));

    var choices = coordinator(requests, drafts).languageChoices();

    assertFalse(choices.isEmpty());
    assertTrue(
        choices.stream()
            .allMatch(choice -> choice.label().endsWith(" (" + choice.languageCode() + ")")));
  }

  @Test
  void messageRequestSendsTrimmedIdAndStoredMessage() {
    coordinator(requests, drafts).requestMessageTranslation(" m1 ", " en ");

    verify(requests)
        .requestManualMessageTranslation(
            CHANNEL, Instant.ofEpochMilli(1_700_000_000_000L), "alice", "m1", "hola", "en");
  }

  @Test
  void messageRequestUsesCurrentTimeWhenStoredTimeIsMissing() {
    source.set(new MessageTranslationSource("m1", LogKind.CHAT, "alice", "hola", null));
    Instant before = Instant.now();

    coordinator(requests, drafts).requestMessageTranslation("m1", "en");

    ArgumentCaptor<Instant> at = ArgumentCaptor.forClass(Instant.class);
    verify(requests)
        .requestManualMessageTranslation(any(), at.capture(), any(), any(), any(), any());
    assertFalse(at.getValue().isBefore(before));
    assertFalse(at.getValue().isAfter(Instant.now()));
  }

  @Test
  void messageRequestIsIgnoredWhenIncomplete() {
    ChatTranslationCoordinator coordinator = coordinator(requests, drafts);
    coordinator.requestMessageTranslation(" ", "en");
    coordinator.requestMessageTranslation("m1", null);
    source.set(new MessageTranslationSource("m1", LogKind.CHAT, "alice", " ", 1L));
    coordinator.requestMessageTranslation("m1", "en");
    source.set(null);
    coordinator.requestMessageTranslation("m1", "en");
    target.set(null);
    coordinator.requestMessageTranslation("m1", "en");

    verifyNoInteractions(requests);
  }

  @Test
  void draftActionFollowsSettingsUntilClosed() throws Exception {
    when(settingsPort.get()).thenReturn(settings(false));
    ChatTranslationCoordinator coordinator = coordinator(requests, drafts);
    coordinator.bind();
    verify(inputPanel).setOutboundTranslationActionVisible(false);
    ArgumentCaptor<Consumer<IrcProperties.Client.Translation>> listener = listenerCaptor();
    verify(settingsPort).addListener(listener.capture());

    when(settingsPort.get()).thenReturn(settings(true));
    listener.getValue().accept(settings(true));
    SwingUtilities.invokeAndWait(() -> {});
    verify(inputPanel).setOutboundTranslationActionVisible(true);

    coordinator.close();
    ArgumentCaptor<Consumer<IrcProperties.Client.Translation>> removed = listenerCaptor();
    verify(settingsPort).removeListener(removed.capture());
    assertSame(listener.getValue(), removed.getValue());
  }

  @Test
  void draftActionStaysHiddenWithoutADraftPort() {
    when(settingsPort.get()).thenReturn(settings(true));
    coordinator(requests, null).bind();

    verify(inputPanel).setOutboundTranslationActionVisible(false);
    verify(inputPanel, never()).setOutboundTranslationActionVisible(true);
  }

  @Test
  void draftRequestOpensDialogForTheTargetItStartedWith() {
    when(settingsPort.get()).thenReturn(settings(true));
    when(inputPanel.getDraftText()).thenReturn("hello");
    CompletableFuture<MessageTranslationResult> result = new CompletableFuture<>();
    when(drafts.translateDraft(CHANNEL, "hello", "de")).thenReturn(result);

    requestDraft(coordinator(requests, drafts));

    var order = inOrder(beforeDraft, dialog);
    order.verify(beforeDraft).accept(CHANNEL);
    ArgumentCaptor<
            java.util.function.Function<
                String, java.util.concurrent.CompletionStage<MessageTranslationResult>>>
        translator = ArgumentCaptor.captor();
    ArgumentCaptor<Consumer<String>> accepted = ArgumentCaptor.captor();
    order
        .verify(dialog)
        .show(
            any(),
            ArgumentMatchers.eq("hello"),
            any(),
            ArgumentMatchers.eq("es"),
            translator.capture(),
            accepted.capture());

    target.set(new TargetRef("libera", "#other"));
    assertSame(result, translator.getValue().apply("de"));

    accepted.getValue().accept("hallo");
    verify(inputPanel).setDraftText("hallo");
    verify(inputPanel).focusInput();
    assertTrue(notices.isEmpty());
  }

  @Test
  void draftRequestExplainsMissingTargetOrDraft() {
    when(settingsPort.get()).thenReturn(settings(true));
    when(inputPanel.getDraftText()).thenReturn("  ");
    ChatTranslationCoordinator coordinator = coordinator(requests, drafts);

    requestDraft(coordinator);
    assertEquals(List.of(EMPTY_DRAFT), notices);

    target.set(null);
    requestDraft(coordinator);
    assertEquals(List.of(EMPTY_DRAFT, NO_TARGET), notices);
    verifyNoInteractions(dialog, beforeDraft);
  }

  @Test
  void draftRequestHidesTheActionWhenTranslationWasTurnedOff() {
    when(settingsPort.get()).thenReturn(settings(false));
    when(inputPanel.getDraftText()).thenReturn("hello");

    requestDraft(coordinator(requests, drafts));

    verify(inputPanel).setOutboundTranslationActionVisible(false);
    verifyNoInteractions(dialog, beforeDraft);
    assertTrue(notices.isEmpty());
  }

  /** Binds the coordinator and presses the input bar's translate action. */
  private void requestDraft(ChatTranslationCoordinator coordinator) {
    clearInvocations(inputPanel);
    coordinator.bind();
    ArgumentCaptor<Runnable> action = ArgumentCaptor.forClass(Runnable.class);
    verify(inputPanel).setOnOutboundTranslationRequested(action.capture());
    clearInvocations(inputPanel);
    action.getValue().run();
  }

  private ChatTranslationCoordinator coordinator(
      MessageTranslationRequestPort requestPort, DraftTranslationPort draftPort) {
    return new ChatTranslationCoordinator(
        "test chat",
        new JPanel(),
        target::get,
        (ref, messageId) -> source.get(),
        inputPanel,
        beforeDraft,
        requestPort,
        settingsPort,
        draftPort,
        new InstalledPluginsPort() {},
        dialog,
        (owner, messageKey, messageType) -> notices.add(messageKey));
  }

  private static ArgumentCaptor<Consumer<IrcProperties.Client.Translation>> listenerCaptor() {
    return ArgumentCaptor.captor();
  }

  private static IrcProperties.Client.Translation settings(boolean enabled) {
    return new IrcProperties.Client.Translation(
        enabled,
        IrcProperties.Client.Translation.Mode.MANUAL,
        "deepl",
        "https://example.invalid/translate",
        "key",
        "en",
        "es",
        false,
        false,
        List.of("en", "es"),
        IrcProperties.Client.Translation.DisplayMode.BELOW_ORIGINAL,
        12_000,
        700,
        3);
  }
}

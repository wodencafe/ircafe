package cafe.woden.ircclient.ui.coordinator;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.irc.port.IrcMediatorInteractionPort;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.bus.TargetActivationBus;
import cafe.woden.ircclient.ui.memoserv.MemoServPanel;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import io.reactivex.rxjava3.subjects.CompletableSubject;
import io.reactivex.rxjava3.subscribers.TestSubscriber;
import java.time.Instant;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

class ChatMemoServCoordinatorTest {

  private static final TargetRef MEMOSERV = TargetRef.memoServ("libera");

  private final MemoServPanel panel = mock(MemoServPanel.class);
  private final IrcMediatorInteractionPort irc = mock(IrcMediatorInteractionPort.class);
  private final TargetActivationBus activationBus = new TargetActivationBus();
  private final TestSubscriber<TargetRef> activations = activationBus.stream().test();
  private final CompositeDisposable pendingSends = new CompositeDisposable();
  private TargetRef activeTarget = MEMOSERV;
  private final ChatMemoServCoordinator coordinator =
      new ChatMemoServCoordinator(panel, () -> activeTarget, activationBus, irc, pendingSends);

  @Test
  void panelCommandIsTrimmedSentToMemoServAndActivatesTarget() {
    when(irc.sendRaw("libera", "PRIVMSG MemoServ :READ 1")).thenReturn(Completable.complete());
    coordinator.bind();
    @SuppressWarnings("unchecked")
    ArgumentCaptor<Consumer<String>> emitter = ArgumentCaptor.forClass(Consumer.class);
    verify(panel).setOnEmitCommand(emitter.capture());

    emitter.getValue().accept("  READ 1 ");

    verify(irc).sendRaw("libera", "PRIVMSG MemoServ :READ 1");
    activations.assertValue(MEMOSERV);
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", "  ", "LIST\nQUIT", "LIST\rQUIT"})
  void blankAndMultiLineCommandsAreDropped(String command) {
    coordinator.sendCommand(command);

    verifyNoInteractions(irc);
    activations.assertNoValues();
  }

  @Test
  void commandsAreDroppedWhenMemoServIsNotActive() {
    activeTarget = new TargetRef("libera", "#java");
    coordinator.sendCommand("LIST");
    activeTarget = null;
    coordinator.sendCommand("LIST");

    verifyNoInteractions(irc);
    activations.assertNoValues();
  }

  @Test
  void disposingPendingSendsCancelsUnfinishedSend() {
    CompletableSubject pending = CompletableSubject.create();
    when(irc.sendRaw("libera", "PRIVMSG MemoServ :LIST")).thenReturn(pending);

    coordinator.sendCommand("LIST");
    assertTrue(pending.hasObservers());
    pendingSends.dispose();

    assertFalse(pending.hasObservers());
  }

  @Test
  void failedSendDoesNotEscape() {
    when(irc.sendRaw("libera", "PRIVMSG MemoServ :LIST"))
        .thenReturn(Completable.error(new IllegalStateException("offline")));

    assertDoesNotThrow(() -> coordinator.sendCommand("LIST"));
  }

  @Test
  void noticesAreForwardedToThePanel() {
    coordinator.observeNotice("libera", Instant.EPOCH, "MemoServ", "You have no memos.");

    verify(panel).observeMemoServNotice("libera", Instant.EPOCH, "MemoServ", "You have no memos.");
  }
}

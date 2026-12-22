package cafe.woden.ircclient.app.core;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.model.TargetRef;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MediatorMemoServObserverTest {

  private static final Instant AT = Instant.parse("2026-04-01T21:10:00Z");
  private static final TargetRef STATUS = new TargetRef("libera", "status");

  private final UiPort ui = mock(UiPort.class);
  private final TargetCoordinator targetCoordinator = mock(TargetCoordinator.class);
  private final MediatorMemoServObserver observer =
      new MediatorMemoServObserver(ui, targetCoordinator);

  @ParameterizedTest
  @ValueSource(strings = {"MemoServ", "memoserv!MemoServ@services.libera.chat", "MemoServ@host"})
  void noticesFromMemoServAreForwardedWhateverIsActive(String from) {
    observe(from, "me", "hello", false, false);

    verify(ui).observeMemoServNotice("libera", AT, from, "hello");
  }

  @Test
  void noticesAddressedToMemoServAreForwarded() {
    observe("services.libera.chat", "MemoServ", "hello", false, false);

    verify(ui).observeMemoServNotice("libera", AT, "services.libera.chat", "hello");
  }

  @ParameterizedTest
  @ValueSource(strings = {"You have 2 new memos.", "- 1 From alice", "Sender    Date sent"})
  void serviceOutputIsForwardedWhileTheMemoServViewIsActive(String text) {
    when(targetCoordinator.getActiveTarget()).thenReturn(TargetRef.memoServ("libera"));

    observe("services.libera.chat", "me", text, false, false);

    verify(ui).observeMemoServNotice("libera", AT, "services.libera.chat", text);
  }

  @Test
  void serviceOutputIsIgnoredWhenAnotherServersMemoServViewIsActive() {
    when(targetCoordinator.getActiveTarget()).thenReturn(TargetRef.memoServ("oftc"));

    observe("services.libera.chat", "me", "You have 2 new memos.", false, false);

    verifyNoInteractions(ui);
  }

  @Test
  void aUsersNoticeIsIgnoredWhileTheMemoServViewIsActive() {
    when(targetCoordinator.getActiveTarget()).thenReturn(TargetRef.memoServ("libera"));

    observe("alice", "me", "did you get my memo?", false, false);
    observe("services.libera.chat", "me", "Welcome back.", false, false);

    verifyNoInteractions(ui);
  }

  @Test
  void ownAndSuppressedNoticesAreIgnored() {
    observe("MemoServ", "me", "hello", true, false);
    observe("MemoServ", "me", "hello", false, true);

    verifyNoInteractions(ui);
  }

  @Test
  void privateMessagesAreForwarded() {
    observer.observePrivateMessage(
        "libera", new IrcEvent.PrivateMessage(AT, "MemoServ", "hello"), "MemoServ");

    verify(ui).observeMemoServNotice("libera", AT, "MemoServ", "hello");
  }

  private void observe(
      String from, String target, String text, boolean fromSelf, boolean suppress) {
    observer.observeNotice(
        "libera", new IrcEvent.Notice(AT, from, target, text), fromSelf, suppress, STATUS);
  }
}

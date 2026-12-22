package cafe.woden.ircclient.app.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.model.TargetRef;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.time.Instant;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;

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

  @Test
  void memoTextIsOnlyLoggedAtDebug() {
    Logger logger = (Logger) LoggerFactory.getLogger(MediatorMemoServObserver.class);
    Level previousLevel = logger.getLevel();
    ListAppender<ILoggingEvent> logs = new ListAppender<>();
    logs.start();
    logger.addAppender(logs);
    logger.setLevel(Level.DEBUG);
    try {
      IrcEvent.Notice notice = new IrcEvent.Notice(AT, "MemoServ", "me", "secret memo");
      observer.traceNotice("libera", notice, false, false, STATUS, "received");
      observer.observeNotice("libera", notice, false, false, STATUS);
      observer.observePrivateMessage(
          "libera", new IrcEvent.PrivateMessage(AT, "MemoServ", "secret memo"), "MemoServ");
    } finally {
      logger.setLevel(previousLevel);
      logger.detachAppender(logs);
    }

    assertEquals(
        Set.of(Level.DEBUG),
        logs.list.stream()
            .filter(event -> event.getFormattedMessage().contains("secret"))
            .map(ILoggingEvent::getLevel)
            .collect(Collectors.toSet()));
  }

  private void observe(
      String from, String target, String text, boolean fromSelf, boolean suppress) {
    observer.observeNotice(
        "libera", new IrcEvent.Notice(AT, from, target, text), fromSelf, suppress, STATUS);
  }
}

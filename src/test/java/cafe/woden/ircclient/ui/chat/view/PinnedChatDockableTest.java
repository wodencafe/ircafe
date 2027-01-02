package cafe.woden.ircclient.ui.chat.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.ReadMarkerFeaturePort;
import cafe.woden.ircclient.app.commands.BackendNamedCommandCatalog;
import cafe.woden.ircclient.app.commands.SlashCommandPresentationCatalog;
import cafe.woden.ircclient.config.api.InstalledPluginsPort;
import cafe.woden.ircclient.irc.port.IrcTypingPort;
import cafe.woden.ircclient.logging.internal.NoOpChatRedactionAuditService;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.backend.BackendUiProfile;
import cafe.woden.ircclient.ui.bus.ActiveInputRouter;
import cafe.woden.ircclient.ui.bus.OutboundLineBus;
import cafe.woden.ircclient.ui.chat.transcript.ChatTranscriptStore;
import cafe.woden.ircclient.ui.coordinator.MessageActionCapabilityPolicy;
import cafe.woden.ircclient.ui.input.CommandHistoryStore;
import cafe.woden.ircclient.ui.input.MessageInputPanel;
import cafe.woden.ircclient.ui.settings.UiSettingsBus;
import io.reactivex.rxjava3.core.Completable;
import java.awt.Component;
import java.awt.Container;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.Predicate;
import javax.swing.JLabel;
import javax.swing.JScrollBar;
import javax.swing.SwingUtilities;
import javax.swing.text.DefaultStyledDocument;
import javax.swing.text.JTextComponent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Types in a pinned chat and scrolls through it. */
class PinnedChatDockableTest {

  private static final TargetRef CHANNEL = new TargetRef("libera", "#ircafe");

  private final ChatTranscriptStore transcripts = mock(ChatTranscriptStore.class);
  private final IrcTypingPort typing = mock(IrcTypingPort.class);
  private final ReadMarkerFeaturePort readMarkers = mock(ReadMarkerFeaturePort.class);
  private PinnedChatDockable chat;

  @AfterEach
  void close() throws Exception {
    onEdt(chat::close);
  }

  @Test
  void tellsOthersThatTheUserIsTyping() throws Exception {
    when(typing.isTypingAvailable("libera")).thenReturn(true);
    when(typing.sendTyping(anyString(), anyString(), anyString()))
        .thenReturn(Completable.complete());
    open(CHANNEL, -1);

    type("hello");
    verify(typing).sendTyping("libera", "#ircafe", "active");

    type("");
    verify(typing).sendTyping("libera", "#ircafe", "done");
  }

  @Test
  void keepsWorkingWhenTypingCannotBeSent() throws Exception {
    when(typing.isTypingAvailable("libera")).thenReturn(true);
    when(typing.sendTyping(anyString(), anyString(), anyString()))
        .thenReturn(Completable.error(new IllegalStateException("offline")));
    open(CHANNEL, -1);

    type("hello");

    verify(typing).sendTyping("libera", "#ircafe", "active");
    assertEquals("hello", read(chat::getDraftText));
  }

  @Test
  void doesNotSendTypingWhereItIsUnavailable() throws Exception {
    open(CHANNEL, -1);
    type("hello");
    verify(typing).typingAvailabilityReason("libera");
    verify(typing, never()).sendTyping(any(), any(), any());
  }

  @Test
  void doesNotSendTypingToTheStatusChat() throws Exception {
    when(typing.isTypingAvailable("libera")).thenReturn(true);
    open(new TargetRef("libera", "status"), -1);
    type("hello");
    verify(typing, never()).sendTyping(any(), any(), any());
  }

  @Test
  void showsWhoIsTypingUntilCleared() throws Exception {
    open(CHANNEL, -1);

    onEdt(() -> chat.showTypingIndicator("alice", "active"));
    assertTrue(read(() -> shows("alice is typing")));

    onEdt(() -> chat.showTypingIndicator("alice", "done"));
    assertFalse(read(() -> shows("alice is typing")));

    onEdt(() -> chat.showTypingIndicator("alice", "active"));
    onEdt(chat::clearTypingIndicator);
    assertFalse(read(() -> shows("alice is typing")));
  }

  @Test
  void keepsTheNewestLineInViewWhenSomeoneStartsTyping() throws Exception {
    open(CHANNEL, -1);
    onEdt(() -> scrollBar().setValue(scrollBar().getMaximum()));

    onEdt(() -> {
      chat.showTypingIndicator("alice", "active");
      layOut(chat);
    });
    onEdt(() -> {});

    assertTrue(read(chat::isTranscriptAtBottom));
  }

  @Test
  void marksAChatAsReadOnceWhenItIsShownAtTheNewestLine() throws Exception {
    supportReadMarkers();
    open(CHANNEL, -1);
    onEdt(chat::onShown);
    onEdt(() -> {});

    verify(readMarkers).send(eq("libera"), eq("#ircafe"), any());
    verify(transcripts).updateReadMarker(eq(CHANNEL), anyLong());
  }

  @Test
  void opensAtTheFirstUnreadMessageAndMarksItReadAtTheEnd() throws Exception {
    supportReadMarkers();
    open(CHANNEL, 0);

    assertFalse(read(chat::isFollowTail));
    assertTrue(read(() -> scrollBar().getValue() < 20), "the first line is in view");
    verify(readMarkers, never()).send(any(), any(), any());

    onEdt(() -> scrollBar().setValue(scrollBar().getMaximum()));

    assertTrue(read(chat::isFollowTail));
    verify(readMarkers).send(eq("libera"), eq("#ircafe"), any());
  }

  @Test
  void stopsFollowingNewLinesAfterScrollingUp() throws Exception {
    open(CHANNEL, -1);
    onEdt(() -> scrollBar().setValue(scrollBar().getMaximum()));
    assertTrue(read(chat::isFollowTail));

    onEdt(() -> scrollBar().setValue(40));

    assertFalse(read(chat::isFollowTail));
    assertEquals(40, read(chat::getSavedScrollValue));
  }

  @Test
  void doesNotMarkTheStatusChatAsRead() throws Exception {
    supportReadMarkers();
    open(new TargetRef("libera", "status"), -1);
    verify(readMarkers, never()).send(any(), any(), any());
  }

  private void supportReadMarkers() {
    when(readMarkers.isAvailable("libera")).thenReturn(true);
    when(readMarkers.send(any(), any(), any())).thenReturn(Completable.complete());
  }

  /** Opens the chat scrolled to its newest line, then lets it jump to unread messages. */
  private void open(TargetRef target, int firstUnreadOffset) throws Exception {
    DefaultStyledDocument lines = new DefaultStyledDocument();
    for (int i = 0; i < 100; i++) lines.insertString(lines.getLength(), "line " + i + "\n", null);
    when(transcripts.document(target)).thenReturn(lines);
    when(transcripts.readMarkerJumpOffset(target)).thenReturn(firstUnreadOffset);
    onEdt(() -> {
      chat =
          new PinnedChatDockable(
              target,
              transcripts,
              mock(UiSettingsBus.class),
              null,
              null,
              mock(CommandHistoryStore.class),
              activated -> {},
              new OutboundLineBus(),
              typing,
              readMarkers,
              mock(MessageActionCapabilityPolicy.class),
              null,
              null,
              null,
              new NoOpChatRedactionAuditService(),
              BackendUiProfile::ircOnly,
              serverId -> "me",
              new ActiveInputRouter(),
              new SlashCommandPresentationCatalog(List.of(), BackendNamedCommandCatalog.empty()),
              new InstalledPluginsPort() {},
              (changed, draft) -> {},
              (closed, draft) -> {});
      chat.setSize(600, 400);
      layOut(chat);
      layOut(chat);
      scrollBar().setValue(scrollBar().getMaximum());
    });
    onEdt(() -> {});
    onEdt(() -> {});
  }

  private JScrollBar scrollBar() {
    return chat.scroll.getVerticalScrollBar();
  }

  private void type(String text) throws Exception {
    onEdt(() -> {
      JTextComponent input =
          find(
              find(chat, MessageInputPanel.class, panel -> true),
              JTextComponent.class,
              JTextComponent::isEditable);
      input.selectAll();
      input.replaceSelection(text);
    });
  }

  private boolean shows(String text) {
    JLabel label = find(chat, JLabel.class, found -> text.equals(found.getText()));
    if (label == null) return false;
    for (Component c = label; c != chat; c = c.getParent()) {
      if (!c.isVisible()) return false;
    }
    return true;
  }

  private static void layOut(Container container) {
    container.doLayout();
    for (Component child : container.getComponents()) {
      if (child instanceof Container nested) layOut(nested);
    }
  }

  private static <T extends Component> T find(Component root, Class<T> type, Predicate<T> wanted) {
    if (type.isInstance(root) && wanted.test(type.cast(root))) return type.cast(root);
    if (!(root instanceof Container container)) return null;
    for (Component child : container.getComponents()) {
      T found = find(child, type, wanted);
      if (found != null) return found;
    }
    return null;
  }

  @FunctionalInterface
  private interface Step {
    void run() throws Exception;
  }

  private static void onEdt(Step step) throws Exception {
    read(() -> {
      step.run();
      return null;
    });
  }

  private static <T> T read(Callable<T> value) throws Exception {
    FutureTask<T> task = new FutureTask<>(value);
    SwingUtilities.invokeAndWait(task);
    return task.get();
  }
}

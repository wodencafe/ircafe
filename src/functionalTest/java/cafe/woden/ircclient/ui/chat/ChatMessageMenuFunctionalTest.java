package cafe.woden.ircclient.ui.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.Ircv3ReadMarkerFeatureSupport;
import cafe.woden.ircclient.app.commands.BackendNamedCommandCatalog;
import cafe.woden.ircclient.app.commands.SlashCommandPresentationCatalog;
import cafe.woden.ircclient.config.api.InstalledPluginsPort;
import cafe.woden.ircclient.irc.port.IrcTypingPort;
import cafe.woden.ircclient.logging.history.ChatHistoryService;
import cafe.woden.ircclient.logging.internal.NoOpChatRedactionAuditService;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.backend.BackendUiProfile;
import cafe.woden.ircclient.ui.bus.ActiveInputRouter;
import cafe.woden.ircclient.ui.bus.OutboundLineBus;
import cafe.woden.ircclient.ui.bus.TargetActivationBus;
import cafe.woden.ircclient.ui.chat.transcript.ChatTranscriptStore;
import cafe.woden.ircclient.ui.chat.view.PinnedChatDockable;
import cafe.woden.ircclient.ui.coordinator.MessageActionCapabilityPolicy;
import cafe.woden.ircclient.ui.input.CommandHistoryStore;
import cafe.woden.ircclient.ui.input.MessageInputPanel;
import cafe.woden.ircclient.ui.settings.UiSettingsBus;
import io.reactivex.rxjava3.subscribers.TestSubscriber;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.event.MouseEvent;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.Predicate;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.text.DefaultStyledDocument;
import javax.swing.text.JTextComponent;
import javax.swing.text.SimpleAttributeSet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;

/** Right-clicks a message in the main chat and in a pinned chat, and uses each menu action. */
class ChatMessageMenuFunctionalTest {

  private static final TargetRef CHANNEL = new TargetRef("libera", "#ircafe");

  private enum Dock {
    MAIN,
    PINNED
  }

  @FunctionalInterface
  private interface Step {
    void run() throws Exception;
  }

  private final DefaultStyledDocument document = new DefaultStyledDocument();
  private final ActiveInputRouter inputRouter = new ActiveInputRouter();
  private final List<Step> cleanup = new ArrayList<>();
  private JComponent dock;
  private ChatTranscriptStore transcripts;
  private ChatHistoryService history;
  private MessageActionCapabilityPolicy server;
  private TestSubscriber<String> commands;
  private TestSubscriber<TargetRef> activated;

  @AfterEach
  void closeDock() throws Exception {
    onEdt(() -> MenuSelectionManager.defaultManager().clearSelectedPath());
    for (Step step : cleanup.reversed()) step.run();
  }

  @ParameterizedTest
  @EnumSource(Dock.class)
  void repliesToTheMessage(Dock kind) throws Exception {
    open(kind);
    supportEverything();
    when(transcripts.messagePreviewById(CHANNEL, "m-1")).thenReturn("alice: hi there");

    choose("Reply to Message…");

    assertTrue(
        read(() ->
            find(JLabel.class, label -> text(label.getText()).contains("alice: hi there"))
                .isShowing()));
    onEdt(() -> {
      input().setText("hello");
      find(JButton.class, button -> text(button.getToolTipText()).equals("Send reply")).doClick(0);
    });
    commands.assertValues("/reply m-1 hello");
    assertActivated(kind);
  }

  @ParameterizedTest
  @EnumSource(Dock.class)
  void jumpsBackToTheMessageBeingAnswered(Dock kind) throws Exception {
    open(kind);
    supportEverything();
    choose("Reply to Message…");

    when(transcripts.messageOffsetById(CHANNEL, "m-1")).thenReturn(2);
    jump();
    commands.assertNoValues();

    when(transcripts.messageOffsetById(CHANNEL, "m-1")).thenReturn(-1);
    jump();
    commands.assertValues("/chathistory around msgid=m-1");
  }

  @ParameterizedTest
  @EnumSource(Dock.class)
  void asksForAMissingMessageEvenIfTheServerWillRefuse(Dock kind) throws Exception {
    open(kind);
    when(server.canReply("libera")).thenReturn(true);
    when(transcripts.messageOffsetById(CHANNEL, "m-1")).thenReturn(-1);
    choose("Reply to Message…");

    jump();

    commands.assertValues("/chathistory around msgid=m-1");
  }

  @ParameterizedTest
  @EnumSource(Dock.class)
  void reactsToTheMessage(Dock kind) throws Exception {
    open(kind);
    supportEverything();

    choose("React to Message…");
    onEdt(() -> item(selectedPopup(), ":heart:").doClick(0));

    commands.assertValues("/react m-1 :heart:");
    assertActivated(kind);
  }

  @ParameterizedTest
  @EnumSource(Dock.class)
  void choosingAReactionAgainRemovesIt(Dock kind) throws Exception {
    open(kind);
    supportEverything();
    when(transcripts.hasReactionFromNick(CHANNEL, "m-1", ":heart:", "me")).thenReturn(true);

    choose("React to Message…");
    onEdt(() -> item(selectedPopup(), ":heart:").doClick(0));

    commands.assertValues("/unreact m-1 :heart:");
  }

  @Test
  void doesNotReactInAnotherChatOpenedMeanwhile() throws Exception {
    open(Dock.MAIN);
    supportEverything();
    TargetRef other = new TargetRef("libera", "#other");
    when(transcripts.document(other)).thenReturn(new DefaultStyledDocument());

    choose("React to Message…");
    onEdt(() -> {
      JMenuItem heart = item(selectedPopup(), ":heart:");
      ((ChatDockable) dock).setActiveTarget(other);
      heart.doClick(0);
    });

    commands.assertNoValues();
  }

  @ParameterizedTest
  @EnumSource(Dock.class)
  void startsCommandsForRemovingAReactionAndEditing(Dock kind) throws Exception {
    open(kind);
    supportEverything();

    choose("Remove Reaction…");
    assertEquals("/unreact m-1 ", read(() -> input().getText()));
    choose("Edit Message…");
    assertEquals("/edit m-1 ", read(() -> input().getText()));

    commands.assertNoValues();
    assertActivated(kind);
  }

  @ParameterizedTest
  @EnumSource(Dock.class)
  void sendsRedactAndHistoryCommands(Dock kind) throws Exception {
    open(kind);
    supportEverything();

    choose("Redact Message…");
    choose("Load Newer History");
    choose("Load Context Around Message…");

    commands.assertValues("/redact m-1", "/chathistory latest *", "/chathistory around msgid=m-1");
    assertActivated(kind);
  }

  @ParameterizedTest
  @EnumSource(Dock.class)
  void disablesWhatTheServerCannotDo(Dock kind) throws Exception {
    open(kind);

    onEdt(() -> {
      JPopupMenu menu = rightClickMessage();
      for (String action :
          List.of(
              "Reply to Message…",
              "React to Message…",
              "Remove Reaction…",
              "Edit Message…",
              "Redact Message…",
              "Load Newer History",
              "Load Context Around Message…")) {
        assertFalse(item(menu, action).isEnabled(), action);
      }
    });
  }

  @Test
  void pinnedChatReloadsRecentHistoryWhenTheServerOnlyPlaysItBack() throws Exception {
    open(Dock.PINNED);
    when(server.canLoadNewerHistory("libera")).thenReturn(true);
    when(history.canReloadRecent(CHANNEL)).thenReturn(true);

    choose("Load Newer History");

    verify(history).reloadRecent(CHANNEL);
    commands.assertNoValues();
  }

  @ParameterizedTest
  @EnumSource(Dock.class)
  void clearsTheChatWithoutReloadingIt(Dock kind) throws Exception {
    open(kind);
    when(history.canReloadRecent(CHANNEL)).thenReturn(true);

    choose("Clear");

    verify(transcripts).clearTarget(CHANNEL);
    verify(history, never()).reloadRecent(any());
  }

  @ParameterizedTest
  @EnumSource(Dock.class)
  void clearsTheChatBeforeReloadingIt(Dock kind) throws Exception {
    open(kind);
    when(history.canReloadRecent(CHANNEL)).thenReturn(true);

    choose("Reload Recent History");

    InOrder order = inOrder(transcripts, history);
    order.verify(transcripts).clearTarget(CHANNEL);
    order.verify(history).reloadRecent(CHANNEL);
  }

  @ParameterizedTest
  @EnumSource(Dock.class)
  void cannotReloadWhereThereIsNoHistory(Dock kind) throws Exception {
    open(kind);

    onEdt(() -> {
      JMenuItem reload = item(rightClickMessage(), "Reload Recent History");
      assertFalse(reload.isEnabled());
      assertEquals(
          "Unavailable: there is no saved or server history for this chat.",
          reload.getToolTipText());
    });
  }

  @ParameterizedTest
  @EnumSource(Dock.class)
  void keepsTheChatIfHistoryIsLostWhileTheMenuIsOpen(Dock kind) throws Exception {
    open(kind);
    when(history.canReloadRecent(CHANNEL)).thenReturn(true);

    onEdt(() -> {
      JMenuItem reload = item(rightClickMessage(), "Reload Recent History");
      when(history.canReloadRecent(CHANNEL)).thenReturn(false);
      reload.doClick(0);
    });

    verify(transcripts, never()).clearTarget(any());
    verify(history, never()).reloadRecent(any());
  }

  private void open(Dock kind) throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "requires a desktop or xvfb-run");
    SimpleAttributeSet ownMessage = new SimpleAttributeSet();
    ownMessage.addAttribute(ChatStyles.ATTR_META_MSGID, "m-1");
    ownMessage.addAttribute(ChatStyles.ATTR_META_DIRECTION, "OUT");
    document.insertString(0, "hi there\n", ownMessage);
    if (kind == Dock.MAIN) openMain();
    else openPinned();
    commands.request(Long.MAX_VALUE);
    onEdt(() -> {
      JFrame frame = new JFrame("Chat");
      frame.add(dock);
      frame.setSize(700, 400);
      frame.setVisible(true);
      cleanup.add(() -> onEdt(frame::dispose));
    });
    onEdt(() -> {});
  }

  private void openMain() throws Exception {
    var fixture = ChatDockableWiringSmokeTest.createFixture();
    cleanup.add(fixture::shutdown);
    ChatDockable chat = fixture.chat();
    dock = chat;
    transcripts = fixture.transcripts();
    history = fixture.chatHistoryService();
    server = fixture.messageActionCapabilityPolicy();
    when(transcripts.document(CHANNEL)).thenReturn(document);
    when(transcripts.readMarkerJumpOffset(any())).thenReturn(-1);
    when(fixture.serverTree().isServerConnected("libera")).thenReturn(true);
    when(fixture.irc().currentNick("libera")).thenReturn(Optional.of("me"));
    onEdt(() -> chat.setActiveTarget(CHANNEL));
    watch(fixture.outboundBus(), fixture.activationBus());
  }

  private void openPinned() throws Exception {
    transcripts = mock(ChatTranscriptStore.class);
    history = mock(ChatHistoryService.class);
    server = mock(MessageActionCapabilityPolicy.class);
    when(transcripts.document(CHANNEL)).thenReturn(document);
    when(transcripts.readMarkerJumpOffset(any())).thenReturn(-1);
    OutboundLineBus outboundBus = new OutboundLineBus();
    TargetActivationBus activationBus = new TargetActivationBus();
    onEdt(() -> {
      PinnedChatDockable chat =
          new PinnedChatDockable(
              CHANNEL,
              transcripts,
              mock(UiSettingsBus.class),
              null,
              history,
              mock(CommandHistoryStore.class),
              activationBus::activate,
              outboundBus,
              mock(IrcTypingPort.class),
              mock(Ircv3ReadMarkerFeatureSupport.class),
              server,
              null,
              null,
              null,
              new NoOpChatRedactionAuditService(),
              BackendUiProfile::ircOnly,
              serverId -> "me",
              inputRouter,
              new SlashCommandPresentationCatalog(List.of(), BackendNamedCommandCatalog.empty()),
              new InstalledPluginsPort() {},
              (target, draft) -> {},
              (target, draft) -> {});
      dock = chat;
      cleanup.add(() -> onEdt(chat::close));
    });
    watch(outboundBus, activationBus);
  }

  private void watch(OutboundLineBus outboundBus, TargetActivationBus activationBus) {
    commands = outboundBus.stream().test();
    activated = activationBus.stream().test();
    cleanup.add(commands::cancel);
    cleanup.add(activated::cancel);
  }

  private void supportEverything() {
    when(server.canReply(anyString())).thenReturn(true);
    when(server.canReact(anyString())).thenReturn(true);
    when(server.canUnreact(anyString())).thenReturn(true);
    when(server.canEdit(anyString())).thenReturn(true);
    when(server.canRedact(anyString())).thenReturn(true);
    when(server.canLoadNewerHistory(anyString())).thenReturn(true);
    when(server.canLoadAroundMessage(anyString())).thenReturn(true);
  }

  /** The chat whose message was used becomes the one that commands and typing go to. */
  private void assertActivated(Dock kind) throws Exception {
    assertFalse(activated.values().isEmpty());
    assertTrue(activated.values().stream().allMatch(CHANNEL::equals));
    if (kind == Dock.PINNED) {
      assertEquals(read(() -> find(MessageInputPanel.class, panel -> true)), inputRouter.active());
    }
  }

  private void choose(String action) throws Exception {
    onEdt(() -> {
      JMenuItem item = item(rightClickMessage(), action);
      assertTrue(item.isEnabled(), action);
      MenuSelectionManager.defaultManager().clearSelectedPath();
      item.doClick(0);
    });
  }

  private void jump() throws Exception {
    onEdt(() -> find(JButton.class, button -> text(button.getText()).equals("Jump")).doClick(0));
  }

  private JPopupMenu rightClickMessage() throws Exception {
    JTextComponent transcript =
        find(JTextComponent.class, component -> component.getDocument() == document);
    Rectangle2D message = transcript.modelToView2D(2);
    transcript.dispatchEvent(
        new MouseEvent(
            transcript,
            MouseEvent.MOUSE_PRESSED,
            System.currentTimeMillis(),
            0,
            (int) message.getX(),
            (int) message.getCenterY(),
            1,
            true,
            MouseEvent.BUTTON3));
    return selectedPopup();
  }

  private static JPopupMenu selectedPopup() {
    for (var element : MenuSelectionManager.defaultManager().getSelectedPath()) {
      if (element instanceof JPopupMenu popup) return popup;
    }
    throw new AssertionError("no menu is open");
  }

  private static JMenuItem item(JPopupMenu menu, String text) {
    for (Component component : menu.getComponents()) {
      if (component instanceof JMenuItem item && text.equals(item.getText())) return item;
    }
    throw new AssertionError("no menu item " + text);
  }

  private JTextComponent input() {
    MessageInputPanel panel = find(MessageInputPanel.class, found -> true);
    return find(panel, JTextComponent.class, JTextComponent::isEditable);
  }

  private <T extends Component> T find(Class<T> type, Predicate<T> wanted) {
    return find(dock, type, wanted);
  }

  private static <T extends Component> T find(Container root, Class<T> type, Predicate<T> wanted) {
    T found = search(root, type, wanted);
    if (found == null) throw new AssertionError("no matching " + type.getSimpleName());
    return found;
  }

  private static <T extends Component> T search(
      Component root, Class<T> type, Predicate<T> wanted) {
    if (type.isInstance(root) && wanted.test(type.cast(root))) return type.cast(root);
    if (!(root instanceof Container container)) return null;
    for (Component child : container.getComponents()) {
      T found = search(child, type, wanted);
      if (found != null) return found;
    }
    return null;
  }

  private static String text(String value) {
    return value == null ? "" : value;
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

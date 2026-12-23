package cafe.woden.ircclient.app.core;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.state.api.PendingEchoMessagePort;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MediatorPendingEchoResolverTest {

  private static final Instant AT = Instant.parse("2026-04-01T21:10:00Z");
  private static final TargetRef CHANNEL = new TargetRef("libera", "#ircafe");
  private static final TargetRef FALLBACK = new TargetRef("libera", "me");
  private static final TargetRef ALICE = new TargetRef("libera", "alice");

  private final UiPort ui = mock(UiPort.class);
  private final PendingEchoMessagePort pendingEchoes = mock(PendingEchoMessagePort.class);
  private final MediatorTargetUiSupport targetUiSupport = mock(MediatorTargetUiSupport.class);
  private final MediatorPendingEchoResolver resolver =
      new MediatorPendingEchoResolver(ui, pendingEchoes, targetUiSupport);

  @BeforeEach
  void postDirectly() {
    when(targetUiSupport.isFromSelf("libera", "me")).thenReturn(true);
    doAnswer(inv -> run(inv.getArgument(3), inv.getArgument(0)))
        .when(targetUiSupport)
        .postTo(any(), any(), anyBoolean(), any());
    doAnswer(inv -> run(inv.getArgument(2), inv.getArgument(0)))
        .when(targetUiSupport)
        .postTo(any(), anyBoolean(), any());
  }

  @Test
  void someoneElsesMessageIsNotAnEcho() {
    assertFalse(
        resolver.tryResolveChannelMessage("libera", CHANNEL, CHANNEL, channelMessage("bob")));

    verifyNoInteractions(pendingEchoes, ui);
  }

  @Test
  void anEchoReplacesThePendingLine() {
    when(pendingEchoes.consumeByTargetAndText(CHANNEL, "me", "hi"))
        .thenReturn(Optional.of(pending(CHANNEL)));
    when(ui.resolvePendingOutgoingChat(CHANNEL, "p1", AT, "me", "hi", "m1", Map.of()))
        .thenReturn(true);

    assertTrue(resolver.tryResolveChannelMessage("libera", CHANNEL, CHANNEL, channelMessage("me")));

    verify(ui, never()).appendChatAt(any(), any(), any(), any(), anyBoolean(), any(), any());
  }

  @Test
  void anEchoIsAppendedWhenThePendingLineIsGone() {
    when(pendingEchoes.consumeByTargetAndText(CHANNEL, "me", "hi"))
        .thenReturn(Optional.of(pending(CHANNEL)));

    assertTrue(resolver.tryResolveChannelMessage("libera", CHANNEL, CHANNEL, channelMessage("me")));

    verify(ui).appendChatAt(CHANNEL, AT, "me", "hi", true, "m1", Map.of());
  }

  @Test
  void aPrivateEchoFallsBackToAnyConversationAndGoesWhereItWasSent() {
    when(pendingEchoes.consumeByTargetAndText(FALLBACK, "me", "hi")).thenReturn(Optional.empty());
    when(pendingEchoes.consumePrivateFallback("libera", "me", "hi"))
        .thenReturn(Optional.of(pending(ALICE)));

    assertTrue(resolver.tryResolvePrivateMessage("libera", FALLBACK, privateMessage(), true));

    verify(targetUiSupport).postTo(eq(ALICE), eq(true), any());
    verify(ui).appendChatAt(ALICE, AT, "me", "hi", true, "m1", Map.of());
  }

  @Test
  void aPrivateEchoThatMayNotOpenTheConversationSkipsTheUnreadRouting() {
    when(pendingEchoes.consumeByTargetAndText(FALLBACK, "me", "hi"))
        .thenReturn(Optional.of(pending(ALICE)));

    assertTrue(resolver.tryResolvePrivateMessage("libera", FALLBACK, privateMessage(), false));

    verify(pendingEchoes, never()).consumePrivateFallback(any(), any(), any());
    verify(targetUiSupport, never()).postTo(any(), anyBoolean(), any());
    verify(ui).appendChatAt(ALICE, AT, "me", "hi", true, "m1", Map.of());
  }

  private static Object run(Consumer<TargetRef> write, TargetRef dest) {
    write.accept(dest);
    return null;
  }

  private static IrcEvent.ChannelMessage channelMessage(String from) {
    return new IrcEvent.ChannelMessage(AT, "#ircafe", from, "hi", "m1", Map.of());
  }

  private static IrcEvent.PrivateMessage privateMessage() {
    return new IrcEvent.PrivateMessage(AT, "me", "hi", "m1", Map.of());
  }

  private static PendingEchoMessagePort.PendingOutboundChat pending(TargetRef target) {
    return new PendingEchoMessagePort.PendingOutboundChat("p1", target, "me", "hi", AT);
  }
}

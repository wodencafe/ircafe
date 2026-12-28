package cafe.woden.ircclient.irc.pircbotx.emit;

import static cafe.woden.ircclient.irc.pircbotx.PircbotxRuntimeTestFixtures.chatHistoryBatches;
import static cafe.woden.ircclient.irc.pircbotx.PircbotxRuntimeTestFixtures.runtime;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.bouncer.api.BouncerDiscoveryEventPort;
import cafe.woden.ircclient.bouncer.internal.BouncerBackendRegistry;
import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.irc.ServerIrcEvent;
import cafe.woden.ircclient.irc.ircv3.Ircv3MultilineAccumulator;
import cafe.woden.ircclient.irc.pircbotx.listener.PircbotxBouncerDiscoveryCoordinator;
import cafe.woden.ircclient.irc.pircbotx.state.PircbotxConnectionState;
import cafe.woden.ircclient.state.internal.ServerIsupportState;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.pircbotx.Channel;
import org.pircbotx.PircBotX;
import org.pircbotx.User;
import org.pircbotx.hooks.events.NoticeEvent;

class PircbotxNoticeEventEmitterTest {

  @Test
  void onNoticeEmitsStructuredNoticeForChannelTarget() {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> events = new ArrayList<>();
    PircbotxNoticeEventEmitter emitter = newEmitter(conn, events, event -> "services");

    NoticeEvent event = notice("services", "hello there", "#ircafe");

    emitter.onNotice(event);

    assertEquals(1, events.size());
    IrcEvent.Notice notice = assertInstanceOf(IrcEvent.Notice.class, events.getFirst().event());
    assertEquals("services", notice.from());
    assertEquals("#ircafe", notice.target());
    assertEquals("hello there", notice.text());
  }

  @Test
  void onNoticeEmitsAlisChannelListEntryAndNotice() {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> events = new ArrayList<>();
    PircbotxNoticeEventEmitter emitter = newEmitter(conn, events, event -> "alis");

    NoticeEvent event = notice("alis", "#java 1200 :Java discussion", null);

    emitter.onNotice(event);

    assertEquals(2, events.size());
    IrcEvent.ChannelListEntry entry =
        assertInstanceOf(IrcEvent.ChannelListEntry.class, events.get(0).event());
    IrcEvent.Notice notice = assertInstanceOf(IrcEvent.Notice.class, events.get(1).event());
    assertEquals("#java", entry.channel());
    assertEquals("alis", notice.from());
    assertEquals("#java 1200 :Java discussion", notice.text());
  }

  @Test
  void onNoticeSuppressesCapturedStatusDiscoveryRows() {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    conn.beginZncListNetworksCapture(System.currentTimeMillis());
    List<ServerIrcEvent> events = new ArrayList<>();
    PircbotxNoticeEventEmitter emitter = newEmitter(conn, events, event -> "*status");

    NoticeEvent event = notice("*status", "| Network |", null);

    emitter.onNotice(event);

    assertEquals(0, events.size());
  }

  @Test
  void onNoticeSuppressesSelfCtcpReplyEcho() {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> events = new ArrayList<>();
    PircbotxNoticeEventEmitter emitter = newEmitter(conn, events, event -> "wodencafe2");

    NoticeEvent event = notice("wodencafe2", "\u0001VERSION IRCafe\u0001", null);
    PircBotX bot = mock(PircBotX.class);
    when(bot.getNick()).thenReturn("wodencafe2");
    when(event.getBot()).thenReturn(bot);

    emitter.onNotice(event);

    assertEquals(0, events.size());
  }

  private static PircbotxNoticeEventEmitter newEmitter(
      PircbotxConnectionState conn,
      List<ServerIrcEvent> events,
      java.util.function.Function<Object, String> senderNickResolver) {
    var runtime = runtime();
    PircbotxRosterEmitter rosterEmitter =
        new PircbotxRosterEmitter("libera", conn, new ServerIsupportState(), events::add);
    PircbotxBouncerDiscoveryCoordinator bouncerDiscovery =
        new PircbotxBouncerDiscoveryCoordinator(
            "libera",
            conn,
            false,
            true,
            new BouncerBackendRegistry(List.of()),
            BouncerDiscoveryEventPort.noOp());
    PircbotxChatHistoryBatchCollector batches = chatHistoryBatches("libera", events::add);
    PircbotxServerResponseEmitter serverResponseEmitter =
        new PircbotxServerResponseEmitter(
            "libera", events::add, runtime.serverTime(), runtime.messageTags());
    return new PircbotxNoticeEventEmitter(
        "libera",
        conn,
        rosterEmitter,
        bouncerDiscovery,
        batches,
        new Ircv3MultilineAccumulator(),
        serverResponseEmitter,
        events::add,
        senderNickResolver,
        runtime.serverTime(),
        runtime.messageTags());
  }

  private static NoticeEvent notice(String nick, String text, String channelName) {
    NoticeEvent event = mock(NoticeEvent.class);
    User user = mock(User.class);
    when(user.getNick()).thenReturn(nick);
    when(event.getUser()).thenReturn(user);
    when(event.getNotice()).thenReturn(text);
    if (channelName != null) {
      Channel channel = mock(Channel.class);
      when(channel.getName()).thenReturn(channelName);
      when(event.getChannel()).thenReturn(channel);
    }
    return event;
  }
}

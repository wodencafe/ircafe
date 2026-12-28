package cafe.woden.ircclient.irc.pircbotx.emit;

import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.irc.ServerIrcEvent;
import java.time.Instant;
import java.util.function.Consumer;
import lombok.AccessLevel;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.pircbotx.hooks.events.TopicEvent;

/** Emits structured topic-change events for a single IRC connection. */
@RequiredArgsConstructor(access = AccessLevel.PUBLIC)
public final class PircbotxTopicEventEmitter {
  @NonNull private final String serverId;
  @NonNull private final Consumer<ServerIrcEvent> emit;

  public void onTopic(TopicEvent event) {
    if (event == null || event.getChannel() == null) return;
    String channel = event.getChannel().getName();
    String topic = event.getTopic();
    if (channel == null || channel.isBlank()) return;

    emit.accept(
        new ServerIrcEvent(
            serverId, new IrcEvent.ChannelTopicUpdated(Instant.now(), channel, topic)));
  }
}

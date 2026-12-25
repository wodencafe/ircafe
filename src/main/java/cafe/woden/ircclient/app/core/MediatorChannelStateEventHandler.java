package cafe.woden.ircclient.app.core;

import cafe.woden.ircclient.app.api.InterceptorEventType;
import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.app.core.mode.InboundModeEventHandler;
import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.model.IrcEventNotificationRule;
import cafe.woden.ircclient.model.TargetRef;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.jmolecules.architecture.layered.ApplicationLayer;
import org.springframework.stereotype.Component;

/** Coordinates channel and target state updates extracted from {@link IrcMediator}. */
@Component
@ApplicationLayer
@RequiredArgsConstructor
public class MediatorChannelStateEventHandler {

  private final UiPort ui;
  private final TargetCoordinator targetCoordinator;
  private final InboundModeEventHandler inboundModeEventHandler;
  private final MediatorHistoryIngestOrchestrator mediatorHistoryIngestOrchestrator;
  private final MediatorAlertNotificationHandler mediatorAlertNotificationHandler;
  private final MediatorTargetUiSupport mediatorTargetUiSupport;
  private final MediatorNotificationSupport mediatorNotificationSupport;

  public void handleChannelModeObserved(String sid, IrcEvent.ChannelModeObserved event) {
    mediatorTargetUiSupport.observeChannelActivity(sid, event.channel());
    inboundModeEventHandler.handleChannelModeObserved(sid, event);
    if (event.kind() == IrcEvent.ChannelModeKind.DELTA) {
      mediatorAlertNotificationHandler.maybeNotifyModeEvents(sid, event);
      mediatorNotificationSupport.recordInterceptorEvent(
          sid,
          event.channel(),
          event.by(),
          mediatorNotificationSupport.learnedHostmaskForNick(sid, event.by()),
          event.details(),
          InterceptorEventType.MODE);
    }
  }

  public void handleChannelTopicUpdated(String sid, IrcEvent.ChannelTopicUpdated event) {
    mediatorTargetUiSupport.observeChannelActivity(sid, event.channel());
    inboundModeEventHandler.onChannelTopicUpdated(sid, event.channel());
    TargetRef channel = new TargetRef(sid, event.channel());
    ui.ensureTargetExists(channel);
    ui.setChannelTopic(channel, event.topic());
    String name = Objects.toString(event.channel(), "").trim();
    String topic = Objects.toString(event.topic(), "").trim();
    String body =
        topic.isEmpty() ? "Topic cleared in " + name : "Topic changed in " + name + ": " + topic;
    mediatorNotificationSupport.notifyIrcEvent(
        IrcEventNotificationRule.EventType.TOPIC_CHANGED,
        sid,
        name,
        null,
        "Topic changed" + (name.isEmpty() ? "" : " in " + name),
        body);
    mediatorNotificationSupport.recordInterceptorEvent(
        sid,
        name,
        "server",
        "",
        topic.isEmpty() ? "(topic cleared)" : topic,
        InterceptorEventType.TOPIC);
  }

  public void handleChatHistoryBatchReceived(String sid, IrcEvent.ChatHistoryBatchReceived event) {
    mediatorTargetUiSupport.observeChannelActivity(sid, event.target());
    mediatorHistoryIngestOrchestrator.onChatHistoryBatchReceived(sid, event);
  }

  public void handleZncPlaybackBatchReceived(String sid, IrcEvent.ZncPlaybackBatchReceived event) {
    mediatorHistoryIngestOrchestrator.onZncPlaybackBatchReceived(sid, event);
  }

  public void handleNickListUpdated(String sid, IrcEvent.NickListUpdated event) {
    handleNickListUpdated(sid, event, false);
  }

  public void handleNickListUpdated(
      String sid, IrcEvent.NickListUpdated event, boolean rosterPrepared) {
    mediatorTargetUiSupport.observeChannelActivity(sid, event.channel());
    inboundModeEventHandler.onNickListUpdated(sid, event.channel());
    if (rosterPrepared) {
      targetCoordinator.finishNickListUpdated(sid, event);
    } else {
      targetCoordinator.onNickListUpdated(sid, event);
    }
  }

  public void handleUserHostmaskObserved(String sid, IrcEvent.UserHostmaskObserved event) {
    targetCoordinator.onUserHostmaskObserved(sid, event);
  }
}

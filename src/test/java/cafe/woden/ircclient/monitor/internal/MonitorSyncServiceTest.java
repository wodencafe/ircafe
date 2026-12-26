package cafe.woden.ircclient.monitor.internal;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.irc.ServerIrcEvent;
import cafe.woden.ircclient.irc.port.IrcMonitorPort;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.processors.PublishProcessor;
import io.reactivex.rxjava3.subjects.CompletableSubject;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class MonitorSyncServiceTest {

  private final IrcMonitorPort irc = mock(IrcMonitorPort.class);
  private final MonitorListService monitorListService = mock(MonitorListService.class);
  private final PublishProcessor<ServerIrcEvent> events = PublishProcessor.create();
  private final MonitorSyncService service;

  MonitorSyncServiceTest() {
    when(irc.events()).thenReturn(events.onBackpressureBuffer());
    when(irc.sendRaw(anyString(), anyString())).thenReturn(Completable.complete());
    service = new MonitorSyncService(irc, monitorListService);
  }

  @AfterEach
  void tearDown() {
    service.shutdown();
  }

  @Test
  void readyEventAppliesMonitorListInChunksAndOnlyOncePerConnection() {
    when(irc.isMonitorAvailable("libera")).thenReturn(true);
    when(irc.negotiatedMonitorLimit("libera")).thenReturn(2);
    when(monitorListService.listNicks("libera")).thenReturn(List.of("alice", "bob", "carol"));

    events.onNext(new ServerIrcEvent("libera", connected()));
    events.onNext(new ServerIrcEvent("libera", connectionReady()));

    var order = inOrder(irc);
    order.verify(irc).sendRaw("libera", "MONITOR C");
    order.verify(irc).sendRaw("libera", "MONITOR +alice,bob");
    order.verify(irc).sendRaw("libera", "MONITOR +carol");
    verify(irc, times(3)).sendRaw(eq("libera"), anyString());

    // Additional feature updates after first sync should not replay until reconnect.
    events.onNext(new ServerIrcEvent("libera", connectionFeaturesUpdated()));
    verify(irc, times(3)).sendRaw(eq("libera"), anyString());
  }

  @Test
  void disconnectClearsSyncStateAndReconnectResyncs() {
    when(irc.isMonitorAvailable("libera")).thenReturn(true);
    when(irc.negotiatedMonitorLimit("libera")).thenReturn(0);
    when(monitorListService.listNicks("libera")).thenReturn(List.of("alice"));

    events.onNext(new ServerIrcEvent("libera", connected()));
    events.onNext(new ServerIrcEvent("libera", connectionReady()));
    events.onNext(new ServerIrcEvent("libera", disconnected()));
    events.onNext(new ServerIrcEvent("libera", connected()));
    events.onNext(new ServerIrcEvent("libera", connectionReady()));

    verify(irc, times(2)).sendRaw("libera", "MONITOR C");
    verify(irc, times(2)).sendRaw("libera", "MONITOR +alice");
  }

  @Test
  void doesNotSyncWhenMonitorCapabilityUnavailable() {
    when(irc.isMonitorAvailable("libera")).thenReturn(false);
    when(monitorListService.listNicks("libera")).thenReturn(List.of("alice"));

    events.onNext(new ServerIrcEvent("libera", connected()));
    events.onNext(new ServerIrcEvent("libera", connectionReady()));

    verify(irc, never()).sendRaw(eq("libera"), anyString());
  }

  @Test
  void featureUpdateSyncsWhenMonitorBecomesAvailableAfterReady() {
    when(monitorListService.listNicks("libera")).thenReturn(List.of("alice"));
    events.onNext(new ServerIrcEvent("libera", connected()));
    events.onNext(new ServerIrcEvent("libera", connectionReady()));
    verify(irc, never()).sendRaw(eq("libera"), anyString());

    when(irc.isMonitorAvailable("libera")).thenReturn(true);
    events.onNext(new ServerIrcEvent("libera", connectionFeaturesUpdated()));

    verify(irc).sendRaw("libera", "MONITOR C");
    verify(irc).sendRaw("libera", "MONITOR +alice");
  }

  @Test
  void shutdownDisposesEventsAndPendingSync() {
    CompletableSubject pending = CompletableSubject.create();
    when(irc.isMonitorAvailable("libera")).thenReturn(true);
    when(irc.sendRaw("libera", "MONITOR C")).thenReturn(pending);
    when(monitorListService.listNicks("libera")).thenReturn(List.of("alice"));
    events.onNext(new ServerIrcEvent("libera", connected()));
    events.onNext(new ServerIrcEvent("libera", connectionReady()));
    assertTrue(events.hasSubscribers());
    assertTrue(pending.hasObservers());

    service.shutdown();

    assertFalse(events.hasSubscribers());
    assertFalse(pending.hasObservers());
  }

  private static IrcEvent.Connected connected() {
    return new IrcEvent.Connected(Instant.now(), "irc.example.net", 6697, "ircafe");
  }

  private static IrcEvent.Disconnected disconnected() {
    return new IrcEvent.Disconnected(Instant.now(), "bye");
  }

  private static IrcEvent.ConnectionReady connectionReady() {
    return new IrcEvent.ConnectionReady(Instant.now());
  }

  private static IrcEvent.ConnectionFeaturesUpdated connectionFeaturesUpdated() {
    return new IrcEvent.ConnectionFeaturesUpdated(Instant.now(), "isupport");
  }
}

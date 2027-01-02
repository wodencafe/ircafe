package cafe.woden.ircclient.ui.servertree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.config.api.ServerEntry;
import cafe.woden.ircclient.config.servers.ServerCatalog;
import cafe.woden.ircclient.interceptors.internal.InterceptorStore;
import cafe.woden.ircclient.irc.soju.SojuAutoConnectStore;
import cafe.woden.ircclient.irc.znc.ZncAutoConnectStore;
import cafe.woden.ircclient.notifications.api.NotificationChange;
import cafe.woden.ircclient.notifications.internal.NotificationStore;
import cafe.woden.ircclient.ui.controls.ConnectButton;
import cafe.woden.ircclient.ui.controls.DisconnectButton;
import io.reactivex.rxjava3.processors.PublishProcessor;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/** Closes a real tree that follows changes made elsewhere in the program. */
class ServerTreeDockableShutdownTest {

  private final PublishProcessor<List<ServerEntry>> servers = PublishProcessor.create();
  private final PublishProcessor<NotificationChange> notifications = PublishProcessor.create();
  private final PublishProcessor<InterceptorStore.Change> interceptors = PublishProcessor.create();
  private final PublishProcessor<Map<String, Map<String, Boolean>>> soju =
      PublishProcessor.create();
  private final PublishProcessor<Map<String, Map<String, Boolean>>> znc = PublishProcessor.create();

  @Test
  void followsChangesOnlyUntilItIsClosed() throws Exception {
    AtomicReference<ServerTreeDockable> dockable = new AtomicReference<>();
    SwingUtilities.invokeAndWait(() -> dockable.set(newDockable()));
    assertEquals(List.of(true, true, true, true, true), followed());

    SwingUtilities.invokeAndWait(() -> dockable.get().shutdown());
    assertEquals(List.of(false, false, false, false, false), followed());
  }

  private List<Boolean> followed() {
    return Stream.of(servers, notifications, interceptors, soju, znc)
        .map(PublishProcessor::hasSubscribers)
        .toList();
  }

  private ServerTreeDockable newDockable() {
    ServerCatalog catalog = mock(ServerCatalog.class);
    when(catalog.entries()).thenReturn(List.of());
    when(catalog.updates()).thenReturn(servers);
    NotificationStore notificationStore = mock(NotificationStore.class);
    when(notificationStore.changes()).thenReturn(notifications);
    InterceptorStore interceptorStore = mock(InterceptorStore.class);
    when(interceptorStore.changes()).thenReturn(interceptors);
    SojuAutoConnectStore sojuStore = mock(SojuAutoConnectStore.class);
    when(sojuStore.updates()).thenReturn(soju);
    ZncAutoConnectStore zncStore = mock(ZncAutoConnectStore.class);
    when(zncStore.updates()).thenReturn(znc);
    return ServerTreeDockableTestSupport.newDockable(
        catalog,
        null,
        null,
        sojuStore,
        zncStore,
        new ConnectButton(),
        new DisconnectButton(),
        notificationStore,
        interceptorStore,
        null,
        null);
  }
}

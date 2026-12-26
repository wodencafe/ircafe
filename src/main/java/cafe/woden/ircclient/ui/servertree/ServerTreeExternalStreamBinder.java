package cafe.woden.ircclient.ui.servertree;

import cafe.woden.ircclient.bouncer.api.BouncerAutoConnectStore;
import cafe.woden.ircclient.config.api.ServerCatalogPort;
import cafe.woden.ircclient.config.api.ServerEntry;
import cafe.woden.ircclient.interceptors.api.InterceptorStorePort;
import cafe.woden.ircclient.notifications.api.NotificationQueryPort;
import cafe.woden.ircclient.ui.util.SwingEdt;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.jmolecules.architecture.layered.InterfaceLayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Binds long-lived external store/catalog streams for the server tree. */
@InterfaceLayer
@Component
public final class ServerTreeExternalStreamBinder {
  private static final Logger log = LoggerFactory.getLogger(ServerTreeExternalStreamBinder.class);

  public interface Context {
    CompositeDisposable disposables();

    void syncServers(List<ServerEntry> latest);

    void refreshNotificationsCount(String serverId);

    void refreshInterceptorNodeLabel(String serverId, String interceptorId);

    void refreshInterceptorGroupCount(String serverId);

    void refreshAutoConnectBadges(String backendId);
  }

  public static Context context(
      CompositeDisposable disposables,
      Consumer<List<ServerEntry>> syncServers,
      Consumer<String> refreshNotificationsCount,
      BiConsumer<String, String> refreshInterceptorNodeLabel,
      Consumer<String> refreshInterceptorGroupCount,
      Consumer<String> refreshAutoConnectBadges) {
    Objects.requireNonNull(disposables, "disposables");
    Objects.requireNonNull(syncServers, "syncServers");
    Objects.requireNonNull(refreshNotificationsCount, "refreshNotificationsCount");
    Objects.requireNonNull(refreshInterceptorNodeLabel, "refreshInterceptorNodeLabel");
    Objects.requireNonNull(refreshInterceptorGroupCount, "refreshInterceptorGroupCount");
    Objects.requireNonNull(refreshAutoConnectBadges, "refreshAutoConnectBadges");
    return new Context() {
      @Override
      public CompositeDisposable disposables() {
        return disposables;
      }

      @Override
      public void syncServers(List<ServerEntry> latest) {
        syncServers.accept(latest);
      }

      @Override
      public void refreshNotificationsCount(String serverId) {
        refreshNotificationsCount.accept(serverId);
      }

      @Override
      public void refreshInterceptorNodeLabel(String serverId, String interceptorId) {
        refreshInterceptorNodeLabel.accept(serverId, interceptorId);
      }

      @Override
      public void refreshInterceptorGroupCount(String serverId) {
        refreshInterceptorGroupCount.accept(serverId);
      }

      @Override
      public void refreshAutoConnectBadges(String backendId) {
        refreshAutoConnectBadges.accept(backendId);
      }
    };
  }

  public void bind(
      Context context,
      ServerCatalogPort serverCatalog,
      NotificationQueryPort notificationStore,
      InterceptorStorePort interceptorStore,
      Map<String, BouncerAutoConnectStore> autoConnectStoreByBackendId) {
    Context in = Objects.requireNonNull(context, "context");
    if (serverCatalog != null) {
      in.syncServers(serverCatalog.entries());
      in.disposables()
          .add(
              serverCatalog
                  .updates()
                  .observeOn(SwingEdt.scheduler())
                  .subscribe(
                      in::syncServers,
                      err -> log.error("[ircafe] server catalog stream error", err)));
    }

    if (notificationStore != null) {
      in.disposables()
          .add(
              notificationStore
                  .changes()
                  .observeOn(SwingEdt.scheduler())
                  .subscribe(
                      ch -> in.refreshNotificationsCount(ch.serverId()),
                      err -> log.error("[ircafe] notification store stream error", err)));
    }

    if (interceptorStore != null) {
      in.disposables()
          .add(
              interceptorStore
                  .changes()
                  .observeOn(SwingEdt.scheduler())
                  .subscribe(
                      ch -> {
                        in.refreshInterceptorNodeLabel(ch.serverId(), ch.interceptorId());
                        in.refreshInterceptorGroupCount(ch.serverId());
                      },
                      err -> log.error("[ircafe] interceptor store stream error", err)));
    }

    if (autoConnectStoreByBackendId != null) {
      autoConnectStoreByBackendId.forEach(
          (backendId, store) -> {
            if (store == null) return;
            in.disposables()
                .add(
                    store
                        .updates()
                        .observeOn(SwingEdt.scheduler())
                        .subscribe(
                            __ -> in.refreshAutoConnectBadges(backendId),
                            err ->
                                log.error(
                                    "[ircafe] {} auto-connect store stream error",
                                    backendId,
                                    err)));
          });
    }
  }
}

package cafe.woden.ircclient.ui.coordinator;

import cafe.woden.ircclient.interceptors.api.InterceptorScope;
import cafe.woden.ircclient.interceptors.api.InterceptorStorePort;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.chat.ChatDockable;
import cafe.woden.ircclient.ui.interceptors.InterceptorPanel;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;

/**
 * Owns interceptor-panel active-target coordination and refresh wiring for {@link ChatDockable}.
 */
public final class ChatInterceptorCoordinator {

  private final InterceptorStorePort interceptorStore;
  private final InterceptorPanel interceptorPanel;
  private final Supplier<TargetRef> activeTargetSupplier;
  private final Runnable dockTitleRefresher;
  private final Consumer<TargetRef> targetSelectionHandler;
  private final BiConsumer<TargetRef, String> hitMessageNavigator;

  public ChatInterceptorCoordinator(
      InterceptorStorePort interceptorStore,
      InterceptorPanel interceptorPanel,
      Supplier<TargetRef> activeTargetSupplier,
      Runnable dockTitleRefresher,
      Consumer<TargetRef> targetSelectionHandler,
      BiConsumer<TargetRef, String> hitMessageNavigator) {
    this.interceptorStore = Objects.requireNonNull(interceptorStore, "interceptorStore");
    this.interceptorPanel = Objects.requireNonNull(interceptorPanel, "interceptorPanel");
    this.activeTargetSupplier =
        Objects.requireNonNull(activeTargetSupplier, "activeTargetSupplier");
    this.dockTitleRefresher = Objects.requireNonNull(dockTitleRefresher, "dockTitleRefresher");
    this.targetSelectionHandler =
        Objects.requireNonNull(targetSelectionHandler, "targetSelectionHandler");
    this.hitMessageNavigator = Objects.requireNonNull(hitMessageNavigator, "hitMessageNavigator");
  }

  public void bind(CompositeDisposable disposables) {
    Objects.requireNonNull(disposables, "disposables");

    interceptorPanel.setOnSelectTarget(
        ref -> {
          if (ref == null) return;
          targetSelectionHandler.accept(ref);
        });
    interceptorPanel.setOnJumpToMessage(
        (ref, messageId) -> {
          if (ref == null) return;
          String msgId = Objects.toString(messageId, "").trim();
          if (msgId.isEmpty()) return;
          hitMessageNavigator.accept(ref, msgId);
        });
    interceptorPanel.setOnLocalDefinitionNameChanged(dockTitleRefresher);

    disposables.add(
        interceptorStore
            .changes()
            .subscribe(
                change -> {
                  if (change == null) return;

                  TargetRef activeTarget = activeTargetSupplier.get();
                  if (activeTarget == null || !activeTarget.isInterceptor()) return;
                  String activeScopeServerId =
                      InterceptorScope.scopedServerIdForTarget(activeTarget);
                  if (!Objects.equals(activeScopeServerId, change.serverId())) return;
                  if (!Objects.equals(activeTarget.interceptorId(), change.interceptorId())) return;
                  if (interceptorPanel.consumeLocalDefinitionStoreChangeRefreshSkip()) return;

                  SwingUtilities.invokeLater(
                      () -> {
                        dockTitleRefresher.run();
                        interceptorPanel.setInterceptorTarget(
                            activeTarget.serverId(),
                            activeTarget.networkQualifierToken(),
                            activeTarget.interceptorId());
                      });
                },
                err -> {
                  // Keep chat UI usable even if interceptor updates fail.
                }));
  }

  public void onActiveTargetChanged(TargetRef previousTarget, TargetRef nextTarget) {
    boolean leavingInterceptor = previousTarget != null && previousTarget.isInterceptor();
    boolean enteringInterceptor = nextTarget != null && nextTarget.isInterceptor();
    if (!leavingInterceptor || enteringInterceptor) return;

    try {
      interceptorPanel.setInterceptorTarget("", "", "");
    } catch (Exception ignored) {
    }
  }
}

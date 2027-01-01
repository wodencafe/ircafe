package cafe.woden.ircclient.ui.servertree.actions;

import cafe.woden.ircclient.interceptors.api.InterceptorStorePort;
import cafe.woden.ircclient.model.InterceptorDefinition;
import cafe.woden.ircclient.model.TargetRef;
import java.awt.Component;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.tree.DefaultMutableTreeNode;

/** The interceptors shown in one tree, and what the user can do with them. */
public final class ServerTreeInterceptors {

  private final ServerTreeInterceptorActions actions;
  private final ServerTreeInterceptorActions.Context context;

  /** Creates the interceptors of a tree; without a store, there are none. */
  public ServerTreeInterceptors(
      ServerTreeInterceptorActions actions,
      Component ownerComponent,
      InterceptorStorePort store,
      String groupLabel,
      Consumer<TargetRef> ensureNode,
      Consumer<TargetRef> selectTarget,
      Consumer<TargetRef> removeTarget,
      Function<TargetRef, DefaultMutableTreeNode> leafNode,
      Function<String, DefaultMutableTreeNode> groupNode,
      Consumer<DefaultMutableTreeNode> nodeChanged) {
    this.actions = Objects.requireNonNull(actions, "actions");
    this.context =
        ServerTreeInterceptorActions.context(
            ownerComponent,
            store,
            groupLabel,
            ensureNode,
            selectTarget,
            removeTarget,
            leafNode,
            groupNode,
            nodeChanged);
  }

  /** Whether interceptors can be added and changed. */
  public boolean available() {
    return context.interceptorStore() != null;
  }

  /** Returns the interceptor that a target stands for, or null if there is none. */
  public InterceptorDefinition definition(TargetRef ref) {
    return actions.interceptorDefinition(context, ref);
  }

  /** Whether to show an interceptor as active; anything unknown counts as enabled. */
  public boolean isEnabled(TargetRef ref) {
    return actions.isInterceptorEnabled(context, ref);
  }

  public void setEnabled(TargetRef ref, boolean enabled) {
    actions.setInterceptorEnabled(context, ref, enabled);
  }

  public void promptAndAdd(String serverId) {
    actions.promptAndAddInterceptor(context, serverId);
  }

  public void promptRename(TargetRef ref, String currentLabel) {
    actions.promptRenameInterceptor(context, ref, currentLabel);
  }

  public void confirmDelete(TargetRef ref, String label) {
    actions.confirmDeleteInterceptor(context, ref, label);
  }

  /** Adds a newly shown server's saved interceptors, using a function that must not select them. */
  public void showSaved(String serverId, Consumer<TargetRef> addNode) {
    actions.showSavedInterceptors(context, serverId, addNode);
  }

  /** Shows an interceptor's current name and number of hits. */
  public void refresh(String serverId, String interceptorId) {
    actions.refreshInterceptorNodeLabel(context, serverId, interceptorId);
  }

  /** Refreshes the heading that a server's interceptors are listed below. */
  public void refreshGroup(String serverId) {
    actions.refreshInterceptorGroupCount(context, serverId);
  }
}

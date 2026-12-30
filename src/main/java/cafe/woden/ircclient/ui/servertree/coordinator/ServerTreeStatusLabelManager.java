package cafe.woden.ircclient.ui.servertree.coordinator;

import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeNodeData;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeBouncerServers;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.swing.tree.DefaultMutableTreeNode;
import org.jmolecules.architecture.layered.InterfaceLayer;
import org.springframework.stereotype.Component;

/** Maintains status-node labels for regular server and bouncer-control states. */
@InterfaceLayer
@Component
public final class ServerTreeStatusLabelManager {

  public interface Context {
    String statusLabel();

    String bouncerControlLabel();

    ServerTreeBouncerServers bouncerServers();

    Map<TargetRef, DefaultMutableTreeNode> leaves();

    void nodeChanged(DefaultMutableTreeNode node);
  }

  private record DefaultContext(
      String statusLabel,
      String bouncerControlLabel,
      ServerTreeBouncerServers bouncerServers,
      Map<TargetRef, DefaultMutableTreeNode> leaves,
      NodeChanged nodeChanged)
      implements Context {

    @Override
    public void nodeChanged(DefaultMutableTreeNode node) {
      nodeChanged.nodeChanged(node);
    }
  }

  @FunctionalInterface
  public interface NodeChanged {
    void nodeChanged(DefaultMutableTreeNode node);
  }

  public static Context context(
      String statusLabel,
      String bouncerControlLabel,
      ServerTreeBouncerServers bouncerServers,
      Map<TargetRef, DefaultMutableTreeNode> leaves,
      NodeChanged nodeChanged) {
    return new DefaultContext(
        Objects.toString(statusLabel, "Server"),
        Objects.toString(bouncerControlLabel, "Bouncer Control"),
        Objects.requireNonNull(bouncerServers, "bouncerServers"),
        Objects.requireNonNull(leaves, "leaves"),
        Objects.requireNonNull(nodeChanged, "nodeChanged"));
  }

  public String statusLeafLabelForServer(Context context, String serverId) {
    Context in = Objects.requireNonNull(context, "context");
    String id = normalize(serverId);
    if (id.isEmpty()) return in.statusLabel();
    return in.bouncerServers().isControlServer(id) ? in.bouncerControlLabel() : in.statusLabel();
  }

  public void updateBouncerControlLabels(Context context, Set<String> nextControlServerIds) {
    Context in = Objects.requireNonNull(context, "context");
    Set<String> previous = in.bouncerServers().controlServerIds();
    in.bouncerServers().replaceControlServers(nextControlServerIds);
    Set<String> next = in.bouncerServers().controlServerIds();

    Set<String> all = new HashSet<>(previous);
    all.addAll(next);

    for (String serverId : all) {
      boolean was = previous.contains(serverId);
      boolean now = next.contains(serverId);
      if (was == now) continue;

      TargetRef statusRef = new TargetRef(serverId, "status");
      DefaultMutableTreeNode node = in.leaves().get(statusRef);
      if (node == null) continue;
      Object userObject = node.getUserObject();
      if (!(userObject instanceof ServerTreeNodeData old)) continue;

      String label = now ? in.bouncerControlLabel() : in.statusLabel();
      if (Objects.equals(old.label, label)) continue;

      ServerTreeNodeData relabeled = new ServerTreeNodeData(statusRef, label);
      relabeled.unread = old.unread;
      relabeled.highlightUnread = old.highlightUnread;
      relabeled.detached = old.detached;
      relabeled.detachedWarning = old.detachedWarning;
      relabeled.copyTypingFrom(old);
      node.setUserObject(relabeled);
      in.nodeChanged(node);
    }
  }

  private static String normalize(String value) {
    return Objects.toString(value, "").trim();
  }
}

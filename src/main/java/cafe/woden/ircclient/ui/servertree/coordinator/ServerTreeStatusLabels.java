package cafe.woden.ircclient.ui.servertree.coordinator;

import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeBouncerServers;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.swing.tree.DefaultMutableTreeNode;

/** The names of the status nodes of one tree, which differ for servers that control a bouncer. */
public final class ServerTreeStatusLabels {

  private final ServerTreeStatusLabelManager manager;
  private final ServerTreeStatusLabelManager.Context context;

  public ServerTreeStatusLabels(
      ServerTreeStatusLabelManager manager,
      String statusLabel,
      String bouncerControlLabel,
      ServerTreeBouncerServers bouncerServers,
      Map<TargetRef, DefaultMutableTreeNode> leaves,
      ServerTreeStatusLabelManager.NodeChanged nodeChanged) {
    this.manager = Objects.requireNonNull(manager, "manager");
    this.context =
        ServerTreeStatusLabelManager.context(
            statusLabel, bouncerControlLabel, bouncerServers, leaves, nodeChanged);
  }

  /** Returns the name that the server's status node should have. */
  public String label(String serverId) {
    return manager.statusLeafLabelForServer(context, serverId);
  }

  /** Sets which servers control a bouncer and renames the status nodes that this affects. */
  public void replaceControlServers(Set<String> controlServerIds) {
    manager.updateBouncerControlLabels(context, controlServerIds);
  }
}

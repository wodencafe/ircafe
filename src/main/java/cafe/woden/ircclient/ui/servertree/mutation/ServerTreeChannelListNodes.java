package cafe.woden.ircclient.ui.servertree.mutation;

import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.servertree.model.ServerNodes;
import java.util.Map;
import java.util.Objects;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;

/** Provides the node that holds the channels of a server in one tree. */
public final class ServerTreeChannelListNodes {

  private final ServerTreeChannelListNodeEnsurer ensurer;
  private final ServerTreeChannelListNodeEnsurer.Context context;

  public ServerTreeChannelListNodes(
      ServerTreeChannelListNodeEnsurer ensurer,
      String label,
      Map<TargetRef, DefaultMutableTreeNode> leaves,
      DefaultTreeModel model) {
    this.ensurer = Objects.requireNonNull(ensurer, "ensurer");
    Objects.requireNonNull(model, "model");
    this.context =
        ServerTreeChannelListNodeEnsurer.context(label, leaves, model::nodesWereInserted);
  }

  /** Returns the server's channel list node, adding it first if it is missing. */
  public DefaultMutableTreeNode getOrAdd(ServerNodes server) {
    return ensurer.ensureChannelListNode(context, server);
  }
}

package cafe.woden.ircclient.ui.servertree.model;

import java.util.Objects;
import java.util.function.Predicate;
import javax.swing.tree.DefaultMutableTreeNode;

/** Tells which group a node of one tree is, and which server it belongs to. */
public final class ServerTreeNodeKinds {

  private final ServerTreeNodeClassifier classifier;
  private final ServerTreeNodeClassifier.Context context;

  public ServerTreeNodeKinds(
      ServerTreeNodeClassifier classifier,
      String privateMessagesLabel,
      String interceptorsGroupLabel,
      String monitorGroupLabel,
      String otherGroupLabel,
      Predicate<DefaultMutableTreeNode> isServerNode) {
    this.classifier = Objects.requireNonNull(classifier, "classifier");
    this.context =
        ServerTreeNodeClassifier.context(
            privateMessagesLabel,
            interceptorsGroupLabel,
            monitorGroupLabel,
            otherGroupLabel,
            isServerNode);
  }

  /** Returns the server that the node is or belongs to; empty if there is none. */
  public String owningServerId(DefaultMutableTreeNode node) {
    return classifier.owningServerIdForNode(context, node);
  }

  public boolean isPrivateMessagesGroup(DefaultMutableTreeNode node) {
    return classifier.isPrivateMessagesGroupNode(context, node);
  }

  public boolean isInterceptorsGroup(DefaultMutableTreeNode node) {
    return classifier.isInterceptorsGroupNode(context, node);
  }

  public boolean isMonitorGroup(DefaultMutableTreeNode node) {
    return classifier.isMonitorGroupNode(context, node);
  }

  public boolean isOtherGroup(DefaultMutableTreeNode node) {
    return classifier.isOtherGroupNode(context, node);
  }
}

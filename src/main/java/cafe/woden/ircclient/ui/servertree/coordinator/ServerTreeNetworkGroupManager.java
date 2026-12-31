package cafe.woden.ircclient.ui.servertree.coordinator;

import cafe.woden.ircclient.ui.servertree.ServerTreeBouncerBackends;
import cafe.woden.ircclient.ui.servertree.ServerTreeConventions;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import javax.swing.tree.DefaultMutableTreeNode;
import org.jmolecules.architecture.layered.InterfaceLayer;
import org.springframework.stereotype.Component;

/** Manages lifecycle and lookup of bouncer-network grouping nodes beneath origin servers. */
@InterfaceLayer
@Component
public final class ServerTreeNetworkGroupManager {

  public interface Context {
    /** Returns the backend's group nodes by the bouncer they belong to; changes are kept. */
    Map<String, DefaultMutableTreeNode> groupsByOrigin(String backendId);

    DefaultMutableTreeNode serverNode(String serverId);

    DefaultMutableTreeNode privateMessagesNode(String serverId);
  }

  public static Context context(
      Function<String, DefaultMutableTreeNode> serverNode,
      Function<String, DefaultMutableTreeNode> privateMessagesNode) {
    Objects.requireNonNull(serverNode, "serverNode");
    Objects.requireNonNull(privateMessagesNode, "privateMessagesNode");
    return new Context() {
      private final Map<String, Map<String, DefaultMutableTreeNode>> groupsByBackendId =
          new HashMap<>();

      @Override
      public Map<String, DefaultMutableTreeNode> groupsByOrigin(String backendId) {
        return groupsByBackendId.computeIfAbsent(normalize(backendId), ignored -> new HashMap<>());
      }

      @Override
      public DefaultMutableTreeNode serverNode(String serverId) {
        return serverNode.apply(serverId);
      }

      @Override
      public DefaultMutableTreeNode privateMessagesNode(String serverId) {
        return privateMessagesNode.apply(serverId);
      }
    };
  }

  public DefaultMutableTreeNode getOrCreateNetworksGroupNode(
      Context context, String backendId, String originServerId) {
    Context in = Objects.requireNonNull(context, "context");
    String origin = normalize(originServerId);
    if (origin.isEmpty()) return null;

    Map<String, DefaultMutableTreeNode> groupsByOrigin = in.groupsByOrigin(backendId);
    DefaultMutableTreeNode existing = groupsByOrigin.get(origin);
    if (existing != null) return existing;

    DefaultMutableTreeNode originNode = in.serverNode(origin);
    DefaultMutableTreeNode pmNode = in.privateMessagesNode(origin);
    if (originNode == null || pmNode == null) return null;

    DefaultMutableTreeNode group =
        new DefaultMutableTreeNode(ServerTreeBouncerBackends.defaultNetworksGroupLabel(backendId));
    originNode.insert(group, insertIndexBeforePrivateMessages(originNode, pmNode));
    groupsByOrigin.put(origin, group);
    return group;
  }

  /** Moves the groups of a bouncer that was removed and added again below its new server node. */
  public void reattachGroups(Context context, String originServerId) {
    Context in = Objects.requireNonNull(context, "context");
    String origin = normalize(originServerId);
    DefaultMutableTreeNode originNode = in.serverNode(origin);
    DefaultMutableTreeNode pmNode = in.privateMessagesNode(origin);
    if (originNode == null || pmNode == null) return;

    for (String backendId : ServerTreeBouncerBackends.orderedIds()) {
      DefaultMutableTreeNode group = in.groupsByOrigin(backendId).get(origin);
      if (group == null || group.getParent() == originNode) continue;
      originNode.insert(group, insertIndexBeforePrivateMessages(originNode, pmNode));
    }
  }

  public String backendIdForNetworksGroupNode(Context context, DefaultMutableTreeNode node) {
    Context in = Objects.requireNonNull(context, "context");
    for (String backendId : ServerTreeBouncerBackends.orderedIds()) {
      if (isNetworksGroupNode(in, backendId, node)) {
        return backendId;
      }
    }
    return null;
  }

  public void removeEmptyGroupIfNeeded(Context context, DefaultMutableTreeNode node) {
    Context in = Objects.requireNonNull(context, "context");
    if (node == null || node.getChildCount() > 0) return;

    String backendId = backendIdForNetworksGroupNode(in, node);
    if (backendId == null) return;
    removeGroupNode(node, in.groupsByOrigin(backendId));
  }

  public static String parseOriginFromCompoundServerId(String serverId, String prefix) {
    String id = ServerTreeConventions.normalize(serverId);
    String p = ServerTreeConventions.normalize(prefix);
    if (id.isEmpty() || p.isEmpty() || !id.startsWith(p)) return null;
    int start = p.length();
    int nextColon = id.indexOf(':', start);
    if (nextColon <= start) return null;
    String origin = id.substring(start, nextColon).trim();
    return origin.isEmpty() ? null : origin;
  }

  private static int insertIndexBeforePrivateMessages(
      DefaultMutableTreeNode serverNode, DefaultMutableTreeNode privateMessagesNode) {
    int insertIdx = serverNode.getChildCount();
    int pmIdx = serverNode.getIndex(privateMessagesNode);
    if (pmIdx >= 0) insertIdx = Math.min(insertIdx, pmIdx);
    return Math.min(insertIdx, serverNode.getChildCount());
  }

  private static String normalize(String value) {
    return ServerTreeConventions.normalize(value);
  }

  private static boolean isNetworksGroupNode(
      Context context, String backendId, DefaultMutableTreeNode node) {
    if (node == null) return false;
    return ServerTreeBouncerBackends.defaultNetworksGroupLabel(backendId)
            .equals(node.getUserObject())
        || context.groupsByOrigin(backendId).containsValue(node);
  }

  private static void removeGroupNode(
      DefaultMutableTreeNode node, Map<String, DefaultMutableTreeNode> groupsByOrigin) {
    DefaultMutableTreeNode originNode = (DefaultMutableTreeNode) node.getParent();
    if (originNode != null) {
      originNode.remove(node);
    }
    groupsByOrigin.entrySet().removeIf(entry -> entry.getValue() == node);
  }
}

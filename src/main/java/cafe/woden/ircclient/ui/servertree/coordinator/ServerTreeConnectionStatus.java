package cafe.woden.ircclient.ui.servertree.coordinator;

import cafe.woden.ircclient.app.api.ConnectionState;
import cafe.woden.ircclient.ui.servertree.model.ServerNodes;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeRuntimeState;
import cafe.woden.ircclient.ui.servertree.state.ServerTreeServerRuntimeUiUpdater;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.swing.JTree;
import javax.swing.tree.DefaultTreeModel;

/**
 * Records news about the connections of one tree and shows it in the server rows and the header.
 */
public final class ServerTreeConnectionStatus {

  private final ServerTreeRuntimeHeaderApi api;
  private final ServerTreeRuntimeHeaderApi.Context context;

  /**
   * @param isHoveredServer whether the mouse is over the server, which shows its action buttons
   * @param showHeaderText shows a summary of all connections
   * @param enableHeaderControls says whether "connect all" and "disconnect all" can be used
   */
  public ServerTreeConnectionStatus(
      ServerTreeRuntimeHeaderApi api,
      ServerTreeRuntimeState runtimeState,
      Map<String, ServerNodes> servers,
      JTree tree,
      DefaultTreeModel model,
      Predicate<String> isHoveredServer,
      Consumer<String> showHeaderText,
      BiConsumer<Boolean, Boolean> enableHeaderControls) {
    this.api = Objects.requireNonNull(api, "api");
    this.context =
        ServerTreeRuntimeHeaderApi.context(
            ServerTreeServerRuntimeUiUpdater.context(
                runtimeState, servers, model::nodeChanged, isHoveredServer, tree::repaint),
            showHeaderText,
            enableHeaderControls);
  }

  public void setConnectionState(String serverId, ConnectionState state) {
    api.setServerConnectionState(context, serverId, state);
  }

  /** Records whether the user wants the server to be connected. */
  public void setDesiredOnline(String serverId, boolean desiredOnline) {
    api.setServerDesiredOnline(context, serverId, desiredOnline);
  }

  public void setDiagnostics(String serverId, String lastError, Long nextRetryEpochMs) {
    api.setServerConnectionDiagnostics(context, serverId, lastError, nextRetryEpochMs);
  }

  public void setIdentity(String serverId, String host, int port, String nick, Instant at) {
    api.setServerConnectedIdentity(context, serverId, host, port, nick, at);
  }

  public void setIrcv3Capability(
      String serverId, String capability, String subcommand, boolean enabled) {
    api.setServerIrcv3Capability(context, serverId, capability, subcommand, enabled);
  }

  public void setIsupportToken(String serverId, String name, String value) {
    api.setServerIsupportToken(context, serverId, name, value);
  }

  public void setVersionDetails(
      String serverId,
      String serverName,
      String serverVersion,
      String userModes,
      String channelModes) {
    api.setServerVersionDetails(
        context, serverId, serverName, serverVersion, userModes, channelModes);
  }

  public void setHeaderText(String text) {
    api.setStatusText(context, text);
  }

  public void setHeaderControlsEnabled(boolean connectEnabled, boolean disconnectEnabled) {
    api.setConnectionControlsEnabled(context, connectEnabled, disconnectEnabled);
  }
}

package cafe.woden.ircclient.ui.servertree.view;

import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.icons.SvgIcons;
import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.servertree.model.ServerTreeQuasselNetworkNodeData;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import org.jmolecules.architecture.layered.InterfaceLayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Builds context menus for Quassel network container and empty-state tree nodes. */
@InterfaceLayer
@Component
public final class ServerTreeQuasselNetworkNodeMenuBuilder {
  private static final UiMessages MESSAGES = UiMessages.bundledDefaults();

  private static final Logger log =
      LoggerFactory.getLogger(ServerTreeQuasselNetworkNodeMenuBuilder.class);

  @FunctionalInterface
  public interface TriPredicate<A, B, C> {
    boolean test(A first, B second, C third);
  }

  public interface Context {
    void openPinnedChat(TargetRef ref);

    void connectQuasselNetwork(String serverId, String networkToken);

    void disconnectQuasselNetwork(String serverId, String networkToken);

    void removeQuasselNetwork(String serverId, String networkToken);

    void addQuasselNetwork(String serverId);

    boolean confirmRemoveQuasselNetwork(String serverId, String networkToken, String networkLabel);

    void openQuasselSetup(String serverId);

    void openQuasselNetworkManager(String serverId);

    boolean isQuasselSetupPending(String serverId);
  }

  public static Context context(
      Consumer<TargetRef> openPinnedChat,
      java.util.function.BiConsumer<String, String> connectQuasselNetwork,
      java.util.function.BiConsumer<String, String> disconnectQuasselNetwork,
      java.util.function.BiConsumer<String, String> removeQuasselNetwork,
      Consumer<String> addQuasselNetwork,
      TriPredicate<String, String, String> confirmRemoveQuasselNetwork,
      Consumer<String> openQuasselSetup,
      Consumer<String> openQuasselNetworkManager,
      Function<String, Boolean> isQuasselSetupPending) {
    Objects.requireNonNull(openPinnedChat, "openPinnedChat");
    Objects.requireNonNull(connectQuasselNetwork, "connectQuasselNetwork");
    Objects.requireNonNull(disconnectQuasselNetwork, "disconnectQuasselNetwork");
    Objects.requireNonNull(removeQuasselNetwork, "removeQuasselNetwork");
    Objects.requireNonNull(addQuasselNetwork, "addQuasselNetwork");
    Objects.requireNonNull(confirmRemoveQuasselNetwork, "confirmRemoveQuasselNetwork");
    Objects.requireNonNull(openQuasselSetup, "openQuasselSetup");
    Objects.requireNonNull(openQuasselNetworkManager, "openQuasselNetworkManager");
    Objects.requireNonNull(isQuasselSetupPending, "isQuasselSetupPending");
    return new Context() {
      @Override
      public void openPinnedChat(TargetRef ref) {
        openPinnedChat.accept(ref);
      }

      @Override
      public void connectQuasselNetwork(String serverId, String networkToken) {
        connectQuasselNetwork.accept(serverId, networkToken);
      }

      @Override
      public void disconnectQuasselNetwork(String serverId, String networkToken) {
        disconnectQuasselNetwork.accept(serverId, networkToken);
      }

      @Override
      public void removeQuasselNetwork(String serverId, String networkToken) {
        removeQuasselNetwork.accept(serverId, networkToken);
      }

      @Override
      public void addQuasselNetwork(String serverId) {
        addQuasselNetwork.accept(serverId);
      }

      @Override
      public boolean confirmRemoveQuasselNetwork(
          String serverId, String networkToken, String networkLabel) {
        return confirmRemoveQuasselNetwork.test(serverId, networkToken, networkLabel);
      }

      @Override
      public void openQuasselSetup(String serverId) {
        openQuasselSetup.accept(serverId);
      }

      @Override
      public void openQuasselNetworkManager(String serverId) {
        openQuasselNetworkManager.accept(serverId);
      }

      @Override
      public boolean isQuasselSetupPending(String serverId) {
        return Boolean.TRUE.equals(isQuasselSetupPending.apply(serverId));
      }
    };
  }

  JPopupMenu buildNetworkNodeMenu(Context context, ServerTreeQuasselNetworkNodeData nodeData) {
    Objects.requireNonNull(context, "context");
    if (nodeData == null) return null;
    String serverId = Objects.toString(nodeData.serverId(), "").trim();
    if (serverId.isEmpty()) return null;

    JPopupMenu menu = new JPopupMenu();
    if (!nodeData.emptyState()) {
      String label = Objects.toString(nodeData.label(), "Network").trim();
      String networkToken = Objects.toString(nodeData.networkToken(), "").trim();
      TargetRef channelListRef = TargetRef.channelList(serverId, nodeData.networkToken());
      JMenuItem open =
          new JMenuItem(MESSAGES.text("serverTree.quasselNetworkMenu.openChannelList", label));
      open.setIcon(SvgIcons.action("add", 16));
      open.setDisabledIcon(SvgIcons.actionDisabled("add", 16));
      open.addActionListener(ev -> context.openPinnedChat(channelListRef));
      menu.add(open);

      JMenuItem connect =
          new JMenuItem(MESSAGES.text("serverTree.quasselNetworkMenu.connect", label));
      connect.setIcon(SvgIcons.action("plus", 16));
      connect.setDisabledIcon(SvgIcons.actionDisabled("plus", 16));
      boolean networkTokenKnown = !networkToken.isEmpty();
      boolean networkEnabled = !Boolean.FALSE.equals(nodeData.enabled());
      boolean connected = Boolean.TRUE.equals(nodeData.connected());
      boolean disconnected = Boolean.FALSE.equals(nodeData.connected());
      connect.setEnabled(networkTokenKnown && networkEnabled && !connected);
      connect.addActionListener(ev -> context.connectQuasselNetwork(serverId, networkToken));
      menu.add(connect);

      JMenuItem disconnect =
          new JMenuItem(MESSAGES.text("serverTree.quasselNetworkMenu.disconnect", label));
      disconnect.setIcon(SvgIcons.action("exit", 16));
      disconnect.setDisabledIcon(SvgIcons.actionDisabled("exit", 16));
      disconnect.setEnabled(networkTokenKnown && networkEnabled && !disconnected);
      disconnect.addActionListener(ev -> context.disconnectQuasselNetwork(serverId, networkToken));
      menu.add(disconnect);

      JMenuItem remove =
          new JMenuItem(MESSAGES.text("serverTree.quasselNetworkMenu.remove", label));
      remove.setIcon(SvgIcons.action("close", 16));
      remove.setDisabledIcon(SvgIcons.actionDisabled("close", 16));
      remove.setEnabled(networkTokenKnown);
      remove.addActionListener(ev -> {
        if (!context.confirmRemoveQuasselNetwork(serverId, networkToken, label)) {
          return;
        }
        context.removeQuasselNetwork(serverId, networkToken);
      });
      menu.add(remove);
      menu.addSeparator();
    } else {
      JMenuItem addNetwork =
          new JMenuItem(MESSAGES.text("serverTree.quasselNetworkMenu.addNetwork"));
      addNetwork.setIcon(SvgIcons.action("plus", 16));
      addNetwork.setDisabledIcon(SvgIcons.actionDisabled("plus", 16));
      addNetwork.addActionListener(ev -> context.addQuasselNetwork(serverId));
      menu.add(addNetwork);
      menu.addSeparator();
    }

    JMenuItem manageNetworks =
        new JMenuItem(MESSAGES.text("serverTree.quasselNetworkMenu.manageNetworks"));
    manageNetworks.setIcon(SvgIcons.action("edit", 16));
    manageNetworks.setDisabledIcon(SvgIcons.actionDisabled("edit", 16));
    manageNetworks.addActionListener(ev -> {
      log.info(
          "server-tree menu: Manage Quassel Networks clicked for serverId={} from network-node",
          serverId);
      context.openQuasselNetworkManager(serverId);
    });
    menu.add(manageNetworks);

    if (context.isQuasselSetupPending(serverId)) {
      JMenuItem setup = new JMenuItem(MESSAGES.text("serverTree.quasselNetworkMenu.completeSetup"));
      setup.setIcon(SvgIcons.action("edit", 16));
      setup.setDisabledIcon(SvgIcons.actionDisabled("edit", 16));
      setup.addActionListener(ev -> context.openQuasselSetup(serverId));
      menu.add(setup);
    }

    return menu;
  }
}

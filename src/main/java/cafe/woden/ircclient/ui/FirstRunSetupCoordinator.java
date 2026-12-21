package cafe.woden.ircclient.ui;

import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.config.api.FirstRunSetupConfigPort;
import cafe.woden.ircclient.config.api.ServerRegistryPort;
import cafe.woden.ircclient.ui.servers.FirstRunSetupDialog;
import java.awt.Window;
import org.jmolecules.architecture.layered.InterfaceLayer;
import org.springframework.stereotype.Component;

/** Presents optional setup before first-launch automatic connections or tray minimization. */
@Component
@InterfaceLayer
public final class FirstRunSetupCoordinator {
  private final FirstRunSetupConfigPort config;
  private final ServerRegistryPort servers;

  public FirstRunSetupCoordinator(FirstRunSetupConfigPort config, ServerRegistryPort servers) {
    this.config = config;
    this.servers = servers;
  }

  /** Called on the EDT; returns true when startup should leave connection choices to the user. */
  public boolean showIfNeeded(Window owner) {
    if (!config.shouldOfferSetup()) return false;
    IrcProperties.Server defaults =
        servers.servers().stream()
            .filter(server -> IrcProperties.Server.Backend.IRC.token().equals(server.backendId()))
            .findFirst()
            .orElse(null);
    new FirstRunSetupDialog(owner, config, defaults).setVisible(true);
    return true;
  }
}

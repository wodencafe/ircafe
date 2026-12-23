package cafe.woden.ircclient.irc.soju;

import cafe.woden.ircclient.bouncer.api.BouncerBackendsPort;
import cafe.woden.ircclient.bouncer.api.BouncerConnectionPort;
import cafe.woden.ircclient.bouncer.backend.BouncerNetworkDiscoveryOrchestrator;
import cafe.woden.ircclient.bouncer.spi.BouncerBackendDiscoveryHandler;
import cafe.woden.ircclient.bouncer.spi.BouncerDiscoveredNetwork;
import cafe.woden.ircclient.bouncer.spi.BouncerNetworkMappingStrategy;
import cafe.woden.ircclient.bouncer.spi.BuiltInBouncerBackendIds;
import cafe.woden.ircclient.config.api.BouncerDiscoveryConfigPort;
import cafe.woden.ircclient.config.api.EphemeralServerRegistryPort;
import cafe.woden.ircclient.config.api.ServerRegistryPort;
import java.util.Objects;
import org.jmolecules.architecture.layered.ApplicationLayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Creates/updates ephemeral server entries for Soju-discovered networks.
 *
 * <p>These servers are not persisted to the runtime YAML; they exist only for the duration of the
 * bouncer control session.
 */
@Component
@ApplicationLayer
public class SojuEphemeralNetworkImporter implements BouncerBackendDiscoveryHandler {

  private static final Logger log = LoggerFactory.getLogger(SojuEphemeralNetworkImporter.class);

  private final BouncerNetworkDiscoveryOrchestrator orchestrator;

  @Autowired
  public SojuEphemeralNetworkImporter(
      ServerRegistryPort serverRegistry,
      EphemeralServerRegistryPort ephemeralServers,
      SojuAutoConnectStore autoConnect,
      BouncerDiscoveryConfigPort runtimeConfig,
      BouncerConnectionPort connectionPort,
      BouncerBackendsPort bouncerBackends) {
    this(
        mappingStrategy(bouncerBackends),
        serverRegistry,
        ephemeralServers,
        autoConnect,
        runtimeConfig,
        connectionPort);
  }

  SojuEphemeralNetworkImporter(
      BouncerNetworkMappingStrategy mappingStrategy,
      ServerRegistryPort serverRegistry,
      EphemeralServerRegistryPort ephemeralServers,
      SojuAutoConnectStore autoConnect,
      BouncerDiscoveryConfigPort runtimeConfig,
      BouncerConnectionPort connectionPort) {
    this.orchestrator =
        new BouncerNetworkDiscoveryOrchestrator(
            log,
            Objects.requireNonNull(mappingStrategy, "mappingStrategy"),
            serverRegistry,
            ephemeralServers,
            autoConnect,
            runtimeConfig,
            connectionPort);
  }

  private static BouncerNetworkMappingStrategy mappingStrategy(
      BouncerBackendsPort bouncerBackends) {
    return Objects.requireNonNull(bouncerBackends, "bouncerBackends")
        .mappingStrategyOrMissing(BuiltInBouncerBackendIds.SOJU);
  }

  @Override
  public String backendId() {
    return orchestrator.backendId();
  }

  @Override
  public void onNetworkDiscovered(BouncerDiscoveredNetwork network) {
    orchestrator.onNetworkDiscovered(network);
  }

  @Override
  public void onOriginDisconnected(String originServerId) {
    orchestrator.onOriginDisconnected(originServerId);
  }

  public void onSojuOriginDisconnected(String originServerId) {
    onOriginDisconnected(originServerId);
  }
}

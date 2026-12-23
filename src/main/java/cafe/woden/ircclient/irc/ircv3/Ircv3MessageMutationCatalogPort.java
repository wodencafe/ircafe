package cafe.woden.ircclient.irc.ircv3;

import cafe.woden.ircclient.irc.ircv3.spi.Ircv3MessageMutationProvider;
import java.util.List;
import org.jmolecules.architecture.hexagonal.SecondaryPort;

/** The installed message mutation providers. */
@SecondaryPort
public interface Ircv3MessageMutationCatalogPort {

  /** Returns a renderer backed by this catalog that produces outbound lines only. */
  Ircv3MessageMutationPort outboundRenderer();

  /** Returns a catalog backed by exactly the given providers. */
  static Ircv3MessageMutationCatalogPort fromProviders(
      List<? extends Ircv3MessageMutationProvider> providers) {
    return Ircv3MessageMutationRuntimeCatalog.fromProviders(providers);
  }
}

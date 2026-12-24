package cafe.woden.ircclient.net.internal;

import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.net.NetTlsContext;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.jmolecules.architecture.layered.ApplicationLayer;
import org.springframework.stereotype.Component;

/** Initializes {@link NetTlsContext} from configuration properties. */
@Component
@ApplicationLayer
@RequiredArgsConstructor
public class NetTlsBootstrap {

  private final IrcProperties props;

  @PostConstruct
  public void init() {
    if (props == null || props.client() == null) {
      NetTlsContext.configure(false);
      return;
    }
    NetTlsContext.configure(props.client().tls());
  }
}

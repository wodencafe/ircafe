package cafe.woden.ircclient.net;

import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Resolves the proxy plan a connection made on behalf of a server should use. */
@ApplicationLayer
@SecondaryPort
public interface ServerProxyPlanPort {

  /** Returns a resolved proxy plan for the given server id. */
  ProxyPlan planForServer(String serverId);
}

package cafe.woden.ircclient.logging.internal;

import cafe.woden.ircclient.model.TargetRef;

public interface ChatLogMaintenance {

  boolean enabled();

  void clearTarget(TargetRef target);
}

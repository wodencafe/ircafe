package cafe.woden.ircclient.config.api;

import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

@SecondaryPort
@ApplicationLayer
public interface TimestampRuntimeConfigPort {
  void rememberTimestampsEnabled(boolean enabled);

  void rememberTimestampFormat(String format);

  void rememberTimestampsIncludeChatMessages(boolean includeChatMessages);

  void rememberTimestampsIncludePresenceMessages(boolean includePresenceMessages);
}

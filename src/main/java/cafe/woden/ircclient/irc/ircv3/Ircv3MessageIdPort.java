package cafe.woden.ircclient.irc.ircv3;

import java.util.Map;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Resolves the message id an inbound message carries in its tags. */
@SecondaryPort
@ApplicationLayer
public interface Ircv3MessageIdPort {

  String resolve(Map<String, String> tags);

  String resolve(Map<String, String> tags, String fallbackMessageId);
}

package cafe.woden.ircclient.irc.ircv3;

import cafe.woden.ircclient.irc.ircv3.spi.Ircv3OutboundCommandOperation;
import cafe.woden.ircclient.irc.ircv3.spi.Ircv3OutboundCommandRequest;
import java.util.List;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Builds raw lines for outbound IRCv3 commands through the installed providers. */
@SecondaryPort
@ApplicationLayer
public interface Ircv3OutboundCommandPort {

  List<String> providerIds();

  boolean supports(Ircv3OutboundCommandOperation operation);

  List<String> build(Ircv3OutboundCommandOperation operation, Ircv3OutboundCommandRequest request);

  String buildSingle(Ircv3OutboundCommandOperation operation, Ircv3OutboundCommandRequest request);
}

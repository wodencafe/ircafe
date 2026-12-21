package cafe.woden.ircclient.irc.ircv3;

import java.util.List;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Builds the raw MONITOR command lines. */
@SecondaryPort
@ApplicationLayer
public interface Ircv3MonitorCommandPort {

  String listCommand();

  String statusCommand();

  String clearCommand();

  List<String> addCommands(List<String> nicks, int negotiatedLimit);

  List<String> removeCommands(List<String> nicks, int negotiatedLimit);
}

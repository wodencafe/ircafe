package cafe.woden.ircclient.app.commands;

import org.jmolecules.architecture.hexagonal.PrimaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Parses a line of user input into a command. */
@PrimaryPort
@ApplicationLayer
public interface CommandParserPort {

  ParsedInput parse(String raw);
}

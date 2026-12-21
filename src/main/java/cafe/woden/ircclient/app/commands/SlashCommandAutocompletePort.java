package cafe.woden.ircclient.app.commands;

import cafe.woden.ircclient.app.commands.spi.SlashCommandDescriptor;
import java.util.List;
import org.jmolecules.architecture.hexagonal.PrimaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** The slash commands offered by input autocompletion. */
@ApplicationLayer
@PrimaryPort
public interface SlashCommandAutocompletePort {

  List<SlashCommandDescriptor> autocompleteCommands();
}

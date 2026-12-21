package cafe.woden.ircclient.irc.ircv3;

import java.util.Collection;
import java.util.List;
import org.jmolecules.architecture.hexagonal.SecondaryPort;

/** The IRCv3 capabilities and features known at runtime, built in or contributed by plugins. */
@SecondaryPort
public interface Ircv3ExtensionCatalogPort {

  List<Ircv3ExtensionRegistry.ExtensionDefinition> requestableCapabilities();

  List<String> requestableCapabilityTokens();

  List<Ircv3FeatureAvailabilityEvaluator.Evaluation> evaluateVisibleFeatures(
      Collection<String> enabledCapabilities);

  String requestTokenFor(String name);

  /** Returns a catalog of the built-in extensions only. */
  static Ircv3ExtensionCatalogPort builtInCatalog() {
    return Ircv3ExtensionCatalog.builtInCatalog();
  }
}

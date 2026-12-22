package cafe.woden.ircclient.app.commands;

import cafe.woden.ircclient.config.api.UserCommandAliasesConfigPort;
import cafe.woden.ircclient.model.UserCommandAlias;
import java.util.List;
import java.util.Objects;
import org.jmolecules.architecture.layered.ApplicationLayer;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/** Publishes the current user-command alias list. */
@Component
@Lazy
@ApplicationLayer
public class UserCommandAliasesBus implements UserCommandAliasesPort {

  private volatile List<UserCommandAlias> current;
  private volatile boolean unknownCommandAsRawEnabled;

  public UserCommandAliasesBus(UserCommandAliasesConfigPort runtimeConfig) {
    List<UserCommandAlias> seeded =
        runtimeConfig != null ? runtimeConfig.readUserCommandAliases() : List.of();
    this.current = sanitize(seeded);
    this.unknownCommandAsRawEnabled =
        runtimeConfig != null && runtimeConfig.readUnknownCommandAsRawEnabled(false);
  }

  @Override
  public List<UserCommandAlias> get() {
    return current;
  }

  @Override
  public void set(List<UserCommandAlias> next) {
    List<UserCommandAlias> safe = sanitize(next);
    this.current = safe;
  }

  @Override
  public boolean unknownCommandAsRawEnabled() {
    return unknownCommandAsRawEnabled;
  }

  @Override
  public void setUnknownCommandAsRawEnabled(boolean enabled) {
    this.unknownCommandAsRawEnabled = enabled;
  }

  private static List<UserCommandAlias> sanitize(List<UserCommandAlias> aliases) {
    if (aliases == null) return List.of();
    return List.copyOf(aliases.stream().filter(Objects::nonNull).toList());
  }
}

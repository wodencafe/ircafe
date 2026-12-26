package cafe.woden.ircclient.logging.internal;

import cafe.woden.ircclient.config.properties.ConfigPropertyKeys;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.NoneNestedConditions;

/**
 * Matches when {@link ChatLogDatabaseConfig} is inactive.
 *
 * <p>No-op fallbacks need this as well as {@code @ConditionalOnMissingBean}, which only sees beans
 * from configuration classes that were read earlier. Without it, the package scan order decides
 * whether a fallback is registered next to the database-backed bean.
 */
public class ChatLogDatabaseDisabledCondition extends NoneNestedConditions {

  ChatLogDatabaseDisabledCondition() {
    super(ConfigurationPhase.REGISTER_BEAN);
  }

  @ConditionalOnProperty(
      prefix = ConfigPropertyKeys.IRCAFE_LOGGING_PREFIX,
      name = ConfigPropertyKeys.ENABLED_PROPERTY,
      havingValue = ConfigPropertyKeys.TRUE_VALUE)
  static class DatabaseEnabled {}
}

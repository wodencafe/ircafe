package cafe.woden.ircclient.logging.internal.history;

import cafe.woden.ircclient.logging.history.ChatHistoryService;
import cafe.woden.ircclient.logging.internal.ChatLogDatabaseDisabledCondition;
import org.jmolecules.architecture.layered.InfrastructureLayer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;

/** Provides a no-op {@link ChatHistoryService} when logging is disabled. */
@Configuration
@Conditional(ChatLogDatabaseDisabledCondition.class)
@InfrastructureLayer
public class ChatHistoryServiceConfig {

  @Bean
  @ConditionalOnMissingBean(ChatHistoryService.class)
  public ChatHistoryService noOpChatHistoryService() {
    return new NoOpChatHistoryService();
  }
}

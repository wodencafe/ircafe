package cafe.woden.ircclient.logging.internal;

import cafe.woden.ircclient.logging.viewer.ChatRedactionAuditService;
import org.jmolecules.architecture.layered.InfrastructureLayer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;

@Configuration
@Conditional(ChatLogDatabaseDisabledCondition.class)
@InfrastructureLayer
public class ChatRedactionAuditServiceConfig {

  @Bean
  @ConditionalOnMissingBean(ChatRedactionAuditService.class)
  public ChatRedactionAuditService noOpChatRedactionAuditService() {
    return new NoOpChatRedactionAuditService();
  }
}

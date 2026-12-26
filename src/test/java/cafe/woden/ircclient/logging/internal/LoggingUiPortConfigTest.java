package cafe.woden.ircclient.logging.internal;

import static cafe.woden.ircclient.config.properties.ConfigPropertyKeys.LOGGING_ENABLED_FALSE;
import static cafe.woden.ircclient.config.properties.ConfigPropertyKeys.LOGGING_ENABLED_TRUE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import cafe.woden.ircclient.app.api.MessageTranslation;
import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.app.api.UiTranscriptPort;
import cafe.woden.ircclient.config.properties.LogProperties;
import cafe.woden.ircclient.logging.viewer.ChatRedactionAuditService;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.adapter.SwingUiPort;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mockito;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class LoggingUiPortConfigTest {

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withUserConfiguration(LoggingUiPortConfig.class)
          .withBean(SwingUiPort.class, () -> Mockito.mock(SwingUiPort.class))
          .withBean(ChatLogWriter.class, () -> line -> {})
          .withBean(ChatLogRepository.class, () -> Mockito.mock(ChatLogRepository.class))
          .withBean(ChatRedactionAuditService.class, NoOpChatRedactionAuditService::new)
          .withBean(LogLineFactory.class, LogLineFactory::new)
          .withBean(
              LogProperties.class,
              () -> new LogProperties(true, true, false, true, true, true, 0, 50_000, 250, null));

  @Test
  void loggingUiPortBeanCreatedWhenLoggingEnabled() {
    runner
        .withPropertyValues(LOGGING_ENABLED_TRUE)
        .run(
            ctx -> {
              UiPort ui = ctx.getBean(UiPort.class);
              assertInstanceOf(TranscriptDecoratingUiPort.class, ui);
              assertInstanceOf(
                  LoggingUiPortDecorator.class,
                  ctx.getBean("loggingTranscriptUiPort", UiTranscriptPort.class));
              // SwingUiPort + primary TranscriptDecoratingUiPort
              assertEquals(2, ctx.getBeansOfType(UiPort.class).size());
            });
  }

  @Test
  void loggingUiPortBeanBacksOffWhenLoggingDisabled() {
    runner
        .withPropertyValues(LOGGING_ENABLED_FALSE)
        .run(
            ctx ->
                // Only SwingUiPort remains when the conditional logging decorator is disabled.
                assertEquals(1, ctx.getBeansOfType(UiPort.class).size()));
  }

  @Test
  void loggingUiPortIsPrimaryWhenOtherUiPortBeansExist() {
    runner
        .withBean("baseUiPort", UiPort.class, () -> Mockito.mock(UiPort.class))
        .withPropertyValues(LOGGING_ENABLED_TRUE)
        .run(
            ctx -> {
              UiPort selected = ctx.getBean(UiPort.class);
              assertInstanceOf(TranscriptDecoratingUiPort.class, selected);
              assertInstanceOf(
                  LoggingUiPortDecorator.class,
                  ctx.getBean("loggingTranscriptUiPort", UiTranscriptPort.class));
              // baseUiPort + SwingUiPort + primary TranscriptDecoratingUiPort
              assertEquals(3, ctx.getBeansOfType(UiPort.class).size());
            });
  }

  @Test
  void primaryUiPortDelegatesChannelListMethodsToSwingUiPort() {
    runner
        .withPropertyValues(LOGGING_ENABLED_TRUE)
        .run(
            ctx -> {
              UiPort ui = ctx.getBean(UiPort.class);
              SwingUiPort swing = ctx.getBean(SwingUiPort.class);

              ui.beginChannelList("libera", "Loading /LIST results...");
              ui.appendChannelListEntry("libera", "#ircafe", 42, "The channel topic");
              ui.endChannelList("libera", "End of /LIST.");

              InOrder order = inOrder(swing);
              order.verify(swing).beginChannelList("libera", "Loading /LIST results...");
              order
                  .verify(swing)
                  .appendChannelListEntry("libera", "#ircafe", 42, "The channel topic");
              order.verify(swing).endChannelList("libera", "End of /LIST.");
              verifyNoMoreInteractions(swing);
            });
  }

  @Test
  void transcriptDecoratingUiPortDelegatesMessageTranslationToTranscriptPort() {
    UiPort base = Mockito.mock(UiPort.class);
    UiTranscriptPort transcript = Mockito.mock(UiTranscriptPort.class);
    TranscriptDecoratingUiPort ui = new TranscriptDecoratingUiPort(base, transcript);
    TargetRef target = new TargetRef("libera", "#ircafe");
    Instant at = Instant.ofEpochMilli(6_050L);
    MessageTranslation translation = new MessageTranslation("m-1", "hola", "en", "es", "test");
    Mockito.when(transcript.applyMessageTranslation(target, at, translation)).thenReturn(true);

    assertTrue(ui.applyMessageTranslation(target, at, translation));

    Mockito.verify(transcript).applyMessageTranslation(target, at, translation);
    verifyNoMoreInteractions(base);
  }
}

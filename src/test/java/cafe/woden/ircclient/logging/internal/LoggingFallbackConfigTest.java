package cafe.woden.ircclient.logging.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cafe.woden.ircclient.config.properties.ConfigPropertyKeys;
import cafe.woden.ircclient.irc.playback.PlaybackCursorProvider;
import cafe.woden.ircclient.irc.playback.PlaybackCursorProviderConfig;
import cafe.woden.ircclient.logging.history.ChatHistoryService;
import cafe.woden.ircclient.logging.history.LoadOlderResult;
import cafe.woden.ircclient.logging.history.LogCursor;
import cafe.woden.ircclient.logging.internal.history.ChatHistoryIngestResult;
import cafe.woden.ircclient.logging.internal.history.ChatHistoryIngestor;
import cafe.woden.ircclient.logging.internal.history.ChatHistoryIngestorConfig;
import cafe.woden.ircclient.logging.internal.history.ChatHistoryServiceConfig;
import cafe.woden.ircclient.logging.internal.viewer.ChatLogViewerServiceConfig;
import cafe.woden.ircclient.logging.viewer.ChatLogViewerResult;
import cafe.woden.ircclient.logging.viewer.ChatLogViewerService;
import cafe.woden.ircclient.logging.viewer.ChatRedactionAuditRecord;
import cafe.woden.ircclient.logging.viewer.ChatRedactionAuditService;
import cafe.woden.ircclient.model.TargetRef;
import io.reactivex.rxjava3.core.Single;
import java.util.List;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

class LoggingFallbackConfigTest {

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withUserConfiguration(
              ChatLogWriterConfig.class,
              ChatLogMaintenanceConfig.class,
              ChatRedactionAuditServiceConfig.class,
              ChatLogViewerServiceConfig.class,
              ChatHistoryServiceConfig.class,
              ChatHistoryIngestorConfig.class,
              PlaybackCursorProviderConfig.class);

  @Test
  void fallbackBeansAreAvailableAndNoOp() {
    runner.run(
        ctx -> {
          ChatLogWriter writer = ctx.getBean(ChatLogWriter.class);
          writer.log(null);

          ChatLogMaintenance maintenance = ctx.getBean(ChatLogMaintenance.class);
          assertFalse(maintenance.enabled());
          maintenance.clearTarget(new TargetRef("srv", "#chan"));

          ChatRedactionAuditService redactionAudit = ctx.getBean(ChatRedactionAuditService.class);
          assertFalse(redactionAudit.enabled());
          assertTrue(redactionAudit.findLatest(new TargetRef("srv", "#chan"), "m-1").isEmpty());

          ChatLogViewerService viewer = ctx.getBean(ChatLogViewerService.class);
          assertFalse(viewer.enabled());
          ChatLogViewerResult search = viewer.search(null);
          assertNotNull(search);
          assertTrue(search.rows().isEmpty());
          assertEquals(0, search.scannedRows());
          assertTrue(viewer.listUniqueChannels("srv", 20).isEmpty());

          ChatHistoryService history = ctx.getBean(ChatHistoryService.class);
          assertFalse(history.isEnabled());
          TargetRef target = new TargetRef("srv", "#chan");
          assertFalse(history.canLoadOlder(target));

          LoadOlderResult older = history.loadOlder(target, 50).blockingGet();
          assertNotNull(older);
          assertTrue(older.linesOldestFirst().isEmpty());
          assertEquals(new LogCursor(0, 0), older.newOldestCursor());
          assertFalse(older.hasMore());

          ChatHistoryIngestor ingestor = ctx.getBean(ChatHistoryIngestor.class);
          ChatHistoryIngestResult ingest =
              ingestor.ingest("srv", "#chan", "batch-1", List.of()).blockingGet();
          assertNotNull(ingest);
          assertFalse(ingest.enabled());
          assertEquals(0, ingest.total());
          assertEquals(0, ingest.inserted());
          assertEquals(0, ingest.skipped());

          PlaybackCursorProvider playback = ctx.getBean(PlaybackCursorProvider.class);
          assertEquals(OptionalLong.empty(), playback.lastSeenEpochSeconds("srv"));
        });
  }

  @Test
  void customBeansOverrideConditionalFallbacks() {
    new ApplicationContextRunner()
        .withUserConfiguration(
            CustomOverrideConfig.class,
            ChatLogWriterConfig.class,
            ChatLogMaintenanceConfig.class,
            ChatRedactionAuditServiceConfig.class,
            ChatLogViewerServiceConfig.class,
            ChatHistoryServiceConfig.class,
            ChatHistoryIngestorConfig.class,
            PlaybackCursorProviderConfig.class)
        .run(
            ctx -> {
              assertSame(
                  CustomOverrideConfig.CHAT_LOG_WRITER,
                  ctx.getBean("chatLogWriter", ChatLogWriter.class));
              assertSame(
                  CustomOverrideConfig.CHAT_LOG_MAINTENANCE,
                  ctx.getBean("chatLogMaintenance", ChatLogMaintenance.class));
              assertSame(
                  CustomOverrideConfig.CHAT_REDACTION_AUDIT,
                  ctx.getBean("chatRedactionAuditService", ChatRedactionAuditService.class));
              assertSame(
                  CustomOverrideConfig.CHAT_LOG_VIEWER,
                  ctx.getBean("chatLogViewerService", ChatLogViewerService.class));
              assertSame(
                  CustomOverrideConfig.CHAT_HISTORY_SERVICE,
                  ctx.getBean("chatHistoryService", ChatHistoryService.class));
              assertSame(
                  CustomOverrideConfig.CHAT_HISTORY_INGESTOR,
                  ctx.getBean("chatHistoryIngestor", ChatHistoryIngestor.class));
              assertSame(
                  CustomOverrideConfig.PLAYBACK_CURSOR_PROVIDER,
                  ctx.getBean("playbackCursorProvider", PlaybackCursorProvider.class));
            });
  }

  @Test
  void fallbacksStayOutOfTheWayOfDatabaseBeansReadAfterThem() {
    runner
        .withUserConfiguration(CustomOverrideConfig.class)
        .withPropertyValues(ConfigPropertyKeys.LOGGING_ENABLED_TRUE)
        .run(
            ctx -> {
              assertSame(CustomOverrideConfig.CHAT_LOG_WRITER, ctx.getBean(ChatLogWriter.class));
              assertSame(
                  CustomOverrideConfig.CHAT_LOG_MAINTENANCE, ctx.getBean(ChatLogMaintenance.class));
              assertSame(
                  CustomOverrideConfig.CHAT_REDACTION_AUDIT,
                  ctx.getBean(ChatRedactionAuditService.class));
              assertSame(
                  CustomOverrideConfig.CHAT_LOG_VIEWER, ctx.getBean(ChatLogViewerService.class));
              assertSame(
                  CustomOverrideConfig.CHAT_HISTORY_SERVICE, ctx.getBean(ChatHistoryService.class));
            });
  }

  @Configuration(proxyBeanMethods = false)
  static class CustomOverrideConfig {
    static final ChatLogWriter CHAT_LOG_WRITER = line -> {};

    static final ChatLogMaintenance CHAT_LOG_MAINTENANCE =
        new ChatLogMaintenance() {
          @Override
          public boolean enabled() {
            return true;
          }

          @Override
          public void clearTarget(TargetRef target) {}
        };

    static final ChatLogViewerService CHAT_LOG_VIEWER =
        new ChatLogViewerService() {
          @Override
          public boolean enabled() {
            return true;
          }

          @Override
          public ChatLogViewerResult search(
              cafe.woden.ircclient.logging.viewer.ChatLogViewerQuery query) {
            return new ChatLogViewerResult(List.of(), 0, false, false);
          }

          @Override
          public List<String> listUniqueChannels(String serverId, int limit) {
            return List.of("#custom");
          }
        };

    static final ChatRedactionAuditService CHAT_REDACTION_AUDIT =
        new ChatRedactionAuditService() {
          @Override
          public boolean enabled() {
            return true;
          }

          @Override
          public void record(ChatRedactionAuditRecord record) {}

          @Override
          public java.util.Optional<ChatRedactionAuditRecord> findLatest(
              TargetRef target, String messageId) {
            return java.util.Optional.empty();
          }
        };

    static final ChatHistoryService CHAT_HISTORY_SERVICE =
        new ChatHistoryService() {
          @Override
          public void onTargetSelected(TargetRef target) {}

          @Override
          public boolean isEnabled() {
            return true;
          }

          @Override
          public boolean canLoadOlder(TargetRef target) {
            return true;
          }

          @Override
          public Single<LoadOlderResult> loadOlder(TargetRef target, int limit) {
            return Single.just(new LoadOlderResult(List.of(), new LogCursor(1, 1), true));
          }

          @Override
          public void reset(TargetRef target) {}
        };

    static final ChatHistoryIngestor CHAT_HISTORY_INGESTOR =
        (serverId, targetHint, batchId, entries) ->
            Single.just(new ChatHistoryIngestResult(true, 0, 0, 0, 0, 0, "ok"));

    static final PlaybackCursorProvider PLAYBACK_CURSOR_PROVIDER = serverId -> OptionalLong.of(42L);

    @Bean
    ChatLogWriter chatLogWriter() {
      return CHAT_LOG_WRITER;
    }

    @Bean
    ChatLogMaintenance chatLogMaintenance() {
      return CHAT_LOG_MAINTENANCE;
    }

    @Bean
    ChatLogViewerService chatLogViewerService() {
      return CHAT_LOG_VIEWER;
    }

    @Bean
    ChatRedactionAuditService chatRedactionAuditService() {
      return CHAT_REDACTION_AUDIT;
    }

    @Bean
    ChatHistoryService chatHistoryService() {
      return CHAT_HISTORY_SERVICE;
    }

    @Bean
    ChatHistoryIngestor chatHistoryIngestor() {
      return CHAT_HISTORY_INGESTOR;
    }

    @Bean
    PlaybackCursorProvider playbackCursorProvider() {
      return PLAYBACK_CURSOR_PROVIDER;
    }
  }
}

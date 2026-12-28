package cafe.woden.ircclient.irc.pircbotx.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.config.IrcPropertiesTestFixtures;
import cafe.woden.ircclient.config.properties.SojuProperties;
import cafe.woden.ircclient.irc.ircv3.Ircv3ExtensionCatalog;
import cafe.woden.ircclient.irc.ircv3.Ircv3RuntimeTestFixtures;
import cafe.woden.ircclient.irc.ircv3.Ircv3StsPolicyService;
import cafe.woden.ircclient.irc.pircbotx.parse.PircbotxInputParserHookInstaller;
import cafe.woden.ircclient.irc.pircbotx.state.PircbotxConnectionState;
import cafe.woden.ircclient.net.NetFloodProtectionContext;
import cafe.woden.ircclient.net.ProxyPlan;
import cafe.woden.ircclient.net.internal.ServerProxyResolver;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.pircbotx.PircBotX;
import org.pircbotx.hooks.ListenerAdapter;
import org.pircbotx.hooks.events.JoinEvent;
import org.pircbotx.hooks.events.NoticeEvent;
import org.pircbotx.hooks.events.ServerResponseEvent;
import org.pircbotx.hooks.events.WhoEvent;

class PircbotxFloodProtectionIntegrationTest {
  @Test
  void restoredChannelsAndPingDoNotWaitForJoinQueriesAndAreNotJoinedAgain() throws Exception {
    IrcProperties.FloodProtection previous = NetFloodProtectionContext.settings();
    NetFloodProtectionContext.configure(new IrcProperties.FloodProtection(2000, 300));
    try (ScriptedServer server = new ScriptedServer(true)) {
      CountDownLatch joined = new CountDownLatch(4);
      CountDownLatch metadata = new CountDownLatch(2);
      PircBotX bot =
          bot(
              server.port(),
              new ListenerAdapter() {
                @Override
                public void onJoin(JoinEvent event) {
                  joined.countDown();
                }

                @Override
                public void onWho(WhoEvent event) {
                  metadata.countDown();
                }

                @Override
                public void onServerResponse(ServerResponseEvent event) {
                  if (event.getCode() == 324) metadata.countDown();
                }
              });
      AtomicReference<Throwable> failure = new AtomicReference<>();
      Thread runner =
          Thread.startVirtualThread(
              () -> {
                try {
                  bot.startBot();
                } catch (Throwable e) {
                  failure.set(e);
                }
              });
      try {
        assertTrue(server.restored.await(10, TimeUnit.SECONDS));
        assertTrue(
            joined.await(2, TimeUnit.SECONDS),
            "incoming self-JOINs must not wait for outgoing WHO/MODE flood credits");
        assertTrue(
            server.pong.await(1, TimeUnit.SECONDS),
            "keepalive behind restored channels must be read immediately");
        List<String> queries = new java.util.ArrayList<>();
        for (int i = 0; i < 5; i++) queries.add(server.queries.poll(5, TimeUnit.SECONDS));
        assertEquals(1, queries.stream().filter("WHO #one"::equals).count());
        assertTrue(queries.contains("MODE #one"));
        assertTrue(
            metadata.await(1, TimeUnit.SECONDS),
            "deferred WHO/MODE replies must still update state");
        assertTrue(bot.getUserChannelDao().getUser("other").isAway());
        assertTrue(bot.getUserChannelDao().getChannel("#one").getMode().contains("n"));
        assertTrue(bot.getUserChannelDao().getChannel("#one").getMode().contains("t"));
        Thread.sleep(500);
        assertTrue(server.joins.isEmpty(), "ZNC-restored channels must not consume JOIN credits");
      } finally {
        bot.close();
        runner.join(3000);
      }
      assertFalse(runner.isAlive());
      assertNull(failure.get());
      assertTrue(server.queries.isEmpty(), "disconnect must cancel queued WHO scans");
      assertNull(server.failure.get());
    } finally {
      NetFloodProtectionContext.configure(previous);
    }
  }

  @Test
  void productionBotSendsUnpacedWhenExplicitlyDisabled() throws Exception {
    IrcProperties.FloodProtection previous = NetFloodProtectionContext.settings();
    NetFloodProtectionContext.configure(new IrcProperties.FloodProtection(false, 10_000, 0));
    try (ScriptedServer server = new ScriptedServer()) {
      PircBotX bot = bot(server.port(), new ListenerAdapter() {});
      assertEquals(0, bot.getConfiguration().getMessageDelay().getDelay());
      // Preferences are captured when building the connection, and take effect on reconnect.
      NetFloodProtectionContext.configure(IrcProperties.FloodProtection.defaults());
      AtomicReference<Throwable> failure = new AtomicReference<>();
      Thread runner =
          Thread.startVirtualThread(
              () -> {
                try {
                  bot.startBot();
                } catch (Throwable e) {
                  failure.set(e);
                }
              });
      try {
        Sent first = server.joins.poll(10, TimeUnit.SECONDS);
        assertNotNull(first);
        assertEquals("JOIN #one", first.line().trim());
        for (String expected : List.of("JOIN #two secret-key", "JOIN #three", "JOIN #four")) {
          Sent next = server.joins.poll(1, TimeUnit.SECONDS);
          assertNotNull(next, "disabled rate limiting must not delay auto-joins");
          assertEquals(expected, next.line().trim());
        }
        assertTrue(server.pong.await(1, TimeUnit.SECONDS));
      } finally {
        bot.close();
        runner.join(3000);
      }
      assertFalse(runner.isAlive());
      assertNull(failure.get());
      server.runner.join(1000);
      assertNull(server.failure.get());
    } finally {
      NetFloodProtectionContext.configure(previous);
    }
  }

  @Test
  void productionBotReadsAndAnswersPingDuringPacedJoinsAndCancelsOnDisconnect() throws Exception {
    IrcProperties.FloodProtection previous = NetFloodProtectionContext.settings();
    NetFloodProtectionContext.configure(
        new IrcProperties.FloodProtection(
            IrcProperties.FloodProtection.defaults().commandIntervalMs(), 300));
    try {
      // Each reconnect builds a fresh bot and must start a fresh, independently cancellable plan.
      for (int attempt = 0; attempt < 2; attempt++) {
        try (ScriptedServer server = new ScriptedServer()) {
          CountDownLatch notice = new CountDownLatch(1);
          PircBotX bot =
              bot(
                  server.port(),
                  new ListenerAdapter() {
                    @Override
                    public void onNotice(NoticeEvent event) {
                      if (event.getMessage().equals("reader-alive")) notice.countDown();
                    }
                  });
          assertEquals(2000, bot.getConfiguration().getMessageDelay().getDelay());
          assertTrue(
              bot.getConfiguration().getAutoJoinChannels().isEmpty(),
              "PircBotX must not auto-join synchronously inside its input parser");
          AtomicReference<Throwable> failure = new AtomicReference<>();
          Thread runner =
              Thread.startVirtualThread(
                  () -> {
                    try {
                      bot.startBot();
                    } catch (Throwable e) {
                      failure.set(e);
                    }
                  });
          try {
            Sent first = server.joins.poll(10, TimeUnit.SECONDS);
            assertNotNull(first);
            assertEquals("JOIN #one", first.line().trim());
            assertTrue(first.at() - server.welcomeAt >= TimeUnit.MILLISECONDS.toNanos(250));
            Sent second = server.joins.poll(1, TimeUnit.SECONDS);
            assertNotNull(second, "the initial two-command burst must not wait for refill");
            assertEquals("JOIN #two secret-key", second.line().trim());
            // PONG and inbound callbacks must complete while the exhausted burst budget refills.
            assertTrue(server.pong.await(1, TimeUnit.SECONDS));
            assertTrue(notice.await(1, TimeUnit.SECONDS));
            Sent third = server.joins.poll(5, TimeUnit.SECONDS);
            assertNotNull(third);
            assertEquals("JOIN #three", third.line().trim());
            assertTrue(third.at() - first.at() >= TimeUnit.MILLISECONDS.toNanos(1900));
          } finally {
            bot.close();
            runner.join(3000);
          }
          assertFalse(runner.isAlive());
          assertNull(failure.get());
          server.runner.join(1000);
          assertTrue(server.joins.isEmpty(), "disconnect must cancel unsent auto-joins");
          assertNull(server.failure.get());
        }
      }
    } finally {
      NetFloodProtectionContext.configure(previous);
    }
  }

  private static PircBotX bot(int port, ListenerAdapter listener) {
    ServerProxyResolver resolver = mock(ServerProxyResolver.class);
    when(resolver.planForServer("test"))
        .thenReturn(
            ProxyPlan.from(new IrcProperties.Proxy(false, "", 0, "", "", true, 2000, 10000)));
    var factory =
        new PircbotxBotFactory(
            resolver,
            new SojuProperties(Map.of(), null),
            null,
            Ircv3ExtensionCatalog.builtInCatalog(),
            Ircv3RuntimeTestFixtures.catalogs());
    var cfg =
        IrcPropertiesTestFixtures.serverBuilder("test")
            .host(InetAddress.getLoopbackAddress().getHostAddress())
            .port(port)
            .tls(false)
            .nick("probe")
            .login("probe")
            .sasl(new IrcProperties.Server.Sasl(false, "", "", "PLAIN", null))
            .nickserv(new IrcProperties.Server.Nickserv(false, "", "", false))
            .autoJoin(List.of("#one", "#two secret-key", "#three", "#four"))
            .build();
    PircBotX bot = factory.build(cfg, "test", listener);
    new PircbotxInputParserHookInstaller(
            mock(Ircv3StsPolicyService.class), Ircv3RuntimeTestFixtures.catalogs())
        .installIrcv3Hook(bot, "test", new PircbotxConnectionState("test"), event -> {});
    return bot;
  }

  private record Sent(String line, long at) {}

  private static final class ScriptedServer implements AutoCloseable {
    final ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
    final BlockingQueue<Sent> joins = new LinkedBlockingQueue<>();
    final CountDownLatch pong = new CountDownLatch(1);
    final CountDownLatch restored = new CountDownLatch(1);
    final BlockingQueue<String> queries = new LinkedBlockingQueue<>();
    final boolean restoreChannels;
    final AtomicReference<Throwable> failure = new AtomicReference<>();
    volatile long welcomeAt;
    volatile Socket socket;
    final Thread runner;

    ScriptedServer() throws IOException {
      this(false);
    }

    ScriptedServer(boolean restoreChannels) throws IOException {
      this.restoreChannels = restoreChannels;
      runner = Thread.startVirtualThread(this::serve);
    }

    int port() {
      return listener.getLocalPort();
    }

    void serve() {
      try (Socket client = listener.accept()) {
        socket = client;
        client.setSoTimeout(15000);
        var reader =
            new BufferedReader(
                new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8));
        var writer =
            new BufferedWriter(
                new OutputStreamWriter(client.getOutputStream(), StandardCharsets.UTF_8));
        String line;
        while ((line = reader.readLine()) != null) {
          if (line.startsWith("CAP LS")) {
            send(writer, ":test CAP * LS :server-time");
          } else if (line.startsWith("CAP REQ :")) {
            send(writer, ":test CAP probe ACK :" + line.substring(9));
          } else if (line.equals("CAP END")) {
            welcomeAt = System.nanoTime();
            send(writer, ":test 001 probe :Welcome");
            send(writer, ":test 002 probe :Your host is test");
            send(writer, ":test 375 probe :- Test server MOTD");
            send(writer, ":test 372 probe :- Test network");
            send(writer, ":test 376 probe :End of MOTD");
            if (restoreChannels) {
              for (String channel : List.of("#one", "#two", "#three", "#four")) {
                send(writer, ":probe!user@host JOIN " + channel);
                send(writer, ":test 353 probe = " + channel + " :probe other");
                send(writer, ":test 366 probe " + channel + " :End of NAMES");
              }
              send(writer, "PING :probe-keepalive");
              restored.countDown();
            }
          } else if (line.startsWith("JOIN ")) {
            joins.add(new Sent(line, System.nanoTime()));
            if (line.trim().equals("JOIN #one")) {
              send(writer, "PING :probe-keepalive");
              send(writer, ":test NOTICE probe :reader-alive");
            }
          } else if (line.contains("PONG") && line.contains("probe-keepalive")) {
            pong.countDown();
          } else if (line.startsWith("WHO ") || line.startsWith("MODE ")) {
            queries.add(line.trim());
            String channel = line.substring(4).trim();
            if (line.startsWith("WHO ")) {
              send(writer, ":test 352 probe " + channel + " user host test other G :0 Other");
              send(writer, ":test 315 probe " + channel + " :End of WHO");
            } else {
              channel = line.substring(5).trim();
              send(writer, ":test 324 probe " + channel + " +nt");
            }
          }
        }
      } catch (SocketException ignored) {
        // Expected when closing the local fixture.
      } catch (Throwable e) {
        failure.set(e);
      }
    }

    private static void send(BufferedWriter writer, String line) throws IOException {
      writer.write(line + "\r\n");
      writer.flush();
    }

    @Override
    public void close() throws Exception {
      listener.close();
      if (socket != null) socket.close();
      runner.join(1000);
    }
  }
}

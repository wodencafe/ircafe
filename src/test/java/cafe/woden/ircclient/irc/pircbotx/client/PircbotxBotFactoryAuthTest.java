package cafe.woden.ircclient.irc.pircbotx.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.config.IrcPropertiesTestFixtures;
import cafe.woden.ircclient.config.properties.SojuProperties;
import cafe.woden.ircclient.irc.ircv3.Ircv3ExtensionCatalog;
import cafe.woden.ircclient.irc.ircv3.Ircv3InboundCommandSignalRuntimeCatalog;
import cafe.woden.ircclient.irc.ircv3.Ircv3RuntimeTestFixtures;
import cafe.woden.ircclient.net.ProxyPlan;
import cafe.woden.ircclient.net.internal.ServerProxyResolver;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.pircbotx.Configuration;
import org.pircbotx.hooks.ListenerAdapter;

class PircbotxBotFactoryAuthTest {

  @Test
  void nickservSettingsAreAppliedToPircBotxConfiguration() {
    ServerProxyResolver proxyResolver = mock(ServerProxyResolver.class);
    when(proxyResolver.planForServer("libera")).thenReturn(ProxyPlan.direct());

    PircbotxBotFactory factory =
        new PircbotxBotFactory(
            proxyResolver,
            new SojuProperties(Map.of(), null),
            null,
            Ircv3ExtensionCatalog.builtInCatalog(),
            Ircv3RuntimeTestFixtures.catalogs());

    IrcProperties.Server server =
        IrcPropertiesTestFixtures.serverBuilder("libera")
            .host("irc.libera.chat")
            .sasl(new IrcProperties.Server.Sasl(false, "", "", "PLAIN", null))
            .nickserv(new IrcProperties.Server.Nickserv(true, "ns-secret", "AuthServ", true))
            .autoJoin(List.of("#ircafe"))
            .build();

    Configuration cfg =
        factory.build(server, "IRCafe test", new ListenerAdapter() {}).getConfiguration();

    assertEquals("ns-secret", cfg.getNickservPassword());
    assertEquals("AuthServ", cfg.getNickservNick());
    assertTrue(cfg.isNickservDelayJoin());
  }

  @Test
  void enablingSaslAndNickservTogetherFailsFast() {
    ServerProxyResolver proxyResolver = mock(ServerProxyResolver.class);
    when(proxyResolver.planForServer("libera")).thenReturn(ProxyPlan.direct());

    PircbotxBotFactory factory =
        new PircbotxBotFactory(
            proxyResolver,
            new SojuProperties(Map.of(), null),
            null,
            Ircv3ExtensionCatalog.builtInCatalog(),
            Ircv3RuntimeTestFixtures.catalogs());

    IrcProperties.Server server =
        IrcPropertiesTestFixtures.serverBuilder("libera")
            .host("irc.libera.chat")
            .sasl(new IrcProperties.Server.Sasl(true, "user", "pw", "PLAIN", null))
            .nickserv(new IrcProperties.Server.Nickserv(true, "ns-secret", "NickServ", true))
            .build();

    IllegalStateException ex =
        assertThrows(
            IllegalStateException.class,
            () -> factory.build(server, "IRCafe test", new ListenerAdapter() {}));
    assertTrue(ex.getMessage().contains("cannot both be enabled"));
  }

  @Test
  void explicitRuntimeCatalogDoesNotFallBackToApplicationClasspath() {
    ServerProxyResolver proxyResolver = mock(ServerProxyResolver.class);

    assertThrows(
        NullPointerException.class,
        () ->
            new PircbotxBotFactory(
                proxyResolver,
                new SojuProperties(Map.of(), null),
                null,
                Ircv3ExtensionCatalog.builtInCatalog(),
                (Ircv3InboundCommandSignalRuntimeCatalog) null));
  }
}

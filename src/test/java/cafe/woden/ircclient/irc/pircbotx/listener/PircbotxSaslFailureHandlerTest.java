package cafe.woden.ircclient.irc.pircbotx.listener;

import static cafe.woden.ircclient.irc.pircbotx.PircbotxRuntimeTestFixtures.runtime;
import static cafe.woden.ircclient.irc.pircbotx.listener.PircbotxListenerRuntimeTestFixtures.saslFailures;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cafe.woden.ircclient.irc.IrcEvent;
import cafe.woden.ircclient.irc.ServerIrcEvent;
import cafe.woden.ircclient.irc.pircbotx.state.PircbotxConnectionState;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class PircbotxSaslFailureHandlerTest {

  @Test
  void parseFailureCodeRecognizesKnownSaslErrors() {
    PircbotxSaslFailureHandler handler =
        saslFailures(
            "libera", new PircbotxConnectionState("libera"), ignored -> {}, false, runtime());

    assertEquals(904, handler.parseFailureCode(":server 904 me :SASL authentication failed"));
    assertEquals(905, handler.parseFailureCode(":server 905 me :SASL message too long"));
    assertNull(handler.parseFailureCode(":server 900 me alice account :You are now logged in"));
  }

  @Test
  void handlePublishesErrorAndSuppressesReconnect() {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    List<ServerIrcEvent> events = new ArrayList<>();
    PircbotxSaslFailureHandler handler =
        saslFailures("libera", conn, events::add, false, runtime());

    handler.handle(905, ":server 905 me :SASL message too long");

    assertEquals(
        "Login failed — SASL authentication failed (payload too long): SASL message too long",
        conn.disconnectReasonOverride());
    assertTrue(conn.autoReconnectSuppressed());
    assertEquals(1, events.size());
    IrcEvent.Error error = assertInstanceOf(IrcEvent.Error.class, events.getFirst().event());
    assertEquals(conn.disconnectReasonOverride(), error.message());
  }

  @Test
  void handleRespectsExistingDisconnectReason() {
    PircbotxConnectionState conn = new PircbotxConnectionState("libera");
    conn.overrideDisconnectReason("already failed");
    List<ServerIrcEvent> events = new ArrayList<>();
    PircbotxSaslFailureHandler handler =
        saslFailures("libera", conn, events::add, false, runtime());

    handler.handle(904, ":server 904 me :SASL authentication failed");

    assertEquals("already failed", conn.disconnectReasonOverride());
    assertTrue(conn.autoReconnectSuppressed());
    assertTrue(events.isEmpty());
  }
}

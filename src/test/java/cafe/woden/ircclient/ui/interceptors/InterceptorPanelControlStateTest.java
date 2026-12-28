package cafe.woden.ircclient.ui.interceptors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import cafe.woden.ircclient.interceptors.api.InterceptorHit;
import cafe.woden.ircclient.model.TargetRef;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class InterceptorPanelControlStateTest {

  @Test
  void hitTargetResolutionHandlesQualifiedChannelsAndPrivateMessages() {
    TargetRef channelTarget =
        InterceptorPanel.targetRefForHit(
            new InterceptorHit(
                "quassel{net:libera}",
                "int-1",
                "Watcher",
                Instant.parse("2026-02-01T10:15:00Z"),
                "#ircafe{net:libera}",
                "alice",
                "alice!u@h",
                "message",
                "Rule 1",
                "hello",
                "msg-1"));
    assertNotNull(channelTarget);
    assertEquals("quassel", channelTarget.serverId());
    assertEquals("#ircafe{net:libera}", channelTarget.target());

    TargetRef privateTarget =
        InterceptorPanel.targetRefForHit(
            new InterceptorHit(
                "libera",
                "int-1",
                "Watcher",
                Instant.parse("2026-02-01T10:15:00Z"),
                "pm:alice",
                "alice",
                "alice!u@h",
                "private-message",
                "Rule 1",
                "hello",
                "msg-2"));
    assertNotNull(privateTarget);
    assertEquals("libera", privateTarget.serverId());
    assertEquals("alice", privateTarget.target());
  }
}

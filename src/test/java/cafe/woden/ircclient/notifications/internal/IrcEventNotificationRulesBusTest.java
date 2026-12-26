package cafe.woden.ircclient.notifications.internal;

import static cafe.woden.ircclient.notifications.IrcEventNotificationRuleTestFixtures.rule;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.config.properties.IrcEventNotificationRuleProperties;
import cafe.woden.ircclient.config.properties.UiProperties;
import cafe.woden.ircclient.model.IrcEventNotificationRule;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class IrcEventNotificationRulesBusTest {

  @Test
  void nullConfigFallsBackToDefaultRules() {
    IrcEventNotificationRulesBus bus = new IrcEventNotificationRulesBus(null);

    List<IrcEventNotificationRule> defaults = bus.get();
    assertNotNull(defaults);
    assertFalse(defaults.isEmpty());
    assertEquals(IrcEventNotificationRule.defaults(), defaults);
  }

  @Test
  void setDropsNullRules() {
    IrcEventNotificationRulesBus bus = new IrcEventNotificationRulesBus(null);
    IrcEventNotificationRule keep =
        rule()
            .enabled(true)
            .eventType(IrcEventNotificationRule.EventType.PRIVATE_MESSAGE_RECEIVED)
            .sourceMode(IrcEventNotificationRule.SourceMode.ANY)
            .sourcePattern(null)
            .channelScope(IrcEventNotificationRule.ChannelScope.ALL)
            .channelPatterns(null)
            .toastEnabled(true)
            .focusScope(IrcEventNotificationRule.FocusScope.ANY)
            .statusBarEnabled(true)
            .notificationsNodeEnabled(true)
            .soundEnabled(false)
            .soundId("NOTIF_1")
            .soundUseCustom(false)
            .soundCustomPath(null)
            .scriptEnabled(false)
            .scriptPath(null)
            .scriptArgs(null)
            .scriptWorkingDirectory(null)
            .build();

    List<IrcEventNotificationRule> mixed = new ArrayList<>();
    mixed.add(null);
    mixed.add(keep);
    mixed.add(null);
    bus.set(mixed);
    assertEquals(List.of(keep), bus.get());
  }

  @Test
  void mapsCtcpFilterFieldsFromConfigRules() {
    IrcEventNotificationRuleProperties propertyRule =
        new IrcEventNotificationRuleProperties(
            true,
            IrcEventNotificationRuleProperties.EventType.CTCP_RECEIVED,
            IrcEventNotificationRuleProperties.SourceMode.OTHERS,
            null,
            IrcEventNotificationRuleProperties.ChannelScope.ALL,
            null,
            true,
            false,
            IrcEventNotificationRuleProperties.FocusScope.BACKGROUND_ONLY,
            true,
            true,
            false,
            "SOMEBODY_SENT_CTCP_1",
            false,
            null,
            false,
            null,
            null,
            null,
            IrcEventNotificationRuleProperties.CtcpMatchMode.LIKE,
            "VERSION",
            IrcEventNotificationRuleProperties.CtcpMatchMode.GLOB,
            "*hexchat*",
            null,
            null);
    UiProperties props = mock(UiProperties.class);
    when(props.ircEventNotificationRules()).thenReturn(List.of(propertyRule));

    IrcEventNotificationRulesBus bus = new IrcEventNotificationRulesBus(props);
    IrcEventNotificationRule mapped = bus.get().getFirst();

    assertEquals(IrcEventNotificationRule.CtcpMatchMode.LIKE, mapped.ctcpCommandMode());
    assertEquals("VERSION", mapped.ctcpCommandPattern());
    assertEquals(IrcEventNotificationRule.CtcpMatchMode.GLOB, mapped.ctcpValueMode());
    assertEquals("*hexchat*", mapped.ctcpValuePattern());
  }
}

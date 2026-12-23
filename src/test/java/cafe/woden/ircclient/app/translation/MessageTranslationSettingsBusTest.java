package cafe.woden.ircclient.app.translation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import cafe.woden.ircclient.config.IrcProperties;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class MessageTranslationSettingsBusTest {

  @Test
  void notifiesListenersWhenSettingsChange() {
    MessageTranslationSettingsBus bus = new MessageTranslationSettingsBus(props(false, "", ""));
    List<IrcProperties.Client.Translation> seen = new ArrayList<>();
    bus.addListener(seen::add);
    IrcProperties.Client.Translation next = props(true, "google-web", "es").client().translation();

    bus.set(next);
    bus.set(next);

    assertEquals(List.of(next), seen);
  }

  @Test
  void settingNullTurnsTranslationOff() {
    MessageTranslationSettingsBus bus =
        new MessageTranslationSettingsBus(props(true, "google-web", "es"));

    bus.set(null);

    assertFalse(bus.get().enabled());
  }

  @Test
  void exposesRootIndependentSettingsSnapshot() {
    MessageTranslationSettingsBus bus =
        new MessageTranslationSettingsBus(props(true, "google-web", "ES"));

    MessageTranslationSettingsSnapshot snapshot = bus.snapshot();

    assertEquals(true, snapshot.enabled());
    assertEquals(MessageTranslationSettingsSnapshot.Mode.AUTO, snapshot.mode());
    assertEquals("google-web", snapshot.backendId());
    assertEquals("auto", snapshot.sourceLanguage());
    assertEquals("es", snapshot.targetLanguage());
    assertEquals(10_000, snapshot.requestTimeoutMs());
    assertEquals(4_000, snapshot.maxRequestChars());
    assertEquals(2, snapshot.maxConcurrentRequests());
  }

  private static IrcProperties props(boolean enabled, String backend, String targetLanguage) {
    return new IrcProperties(
        new IrcProperties.Client(
            "IRCafe",
            null,
            null,
            null,
            null,
            new IrcProperties.Client.Translation(
                enabled,
                IrcProperties.Client.Translation.Mode.AUTO,
                backend,
                "",
                "",
                "auto",
                targetLanguage,
                true,
                true,
                List.of(),
                null,
                10_000,
                4_000,
                2)),
        List.of());
  }
}

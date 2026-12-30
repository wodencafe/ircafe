package cafe.woden.ircclient.ui.shell;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.notify.api.NotificationSoundPort;
import cafe.woden.ircclient.notify.api.PushyNotificationPort;
import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.settings.UiSettings;
import cafe.woden.ircclient.ui.tray.TrayNotificationService;
import org.junit.jupiter.api.Test;

class MemoryWarningNotifierTest {

  private static final long MIB = 1024L * 1024L;
  private static final MemorySnapshot SNAPSHOT =
      new MemorySnapshot(96 * MIB, 96 * MIB, 0L, 100 * MIB);

  private final TrayNotificationService tray = mock(TrayNotificationService.class);
  private final PushyNotificationPort pushy = mock(PushyNotificationPort.class);
  private final NotificationSoundPort sound = mock(NotificationSoundPort.class);
  private final UiSettings settings = mock(UiSettings.class);
  private final MemoryWarningNotifier notifier =
      new MemoryWarningNotifier(UiMessages.bundledDefaults(), tray, pushy, sound);

  @Test
  void warnsInEveryChosenWay() {
    when(settings.memoryUsageWarningToastEnabled()).thenReturn(true);
    when(settings.memoryUsageWarningPushyEnabled()).thenReturn(true);
    when(settings.memoryUsageWarningSoundEnabled()).thenReturn(true);

    notifier.update(SNAPSHOT, true, settings, null);

    verify(tray)
        .notifyCustom(
            eq("local"),
            eq("status"),
            eq("IRCafe Memory Warning"),
            contains("96.0 MiB / 100.0 MiB (96.0%)"),
            eq(true),
            eq(false),
            any(),
            anyBoolean(),
            any(),
            anyBoolean(),
            any());
    verify(pushy)
        .notifyEvent(any(), eq("local"), eq("status"), any(), any(), any(), contains("96.0 MiB"));
    verify(sound).play();
  }

  @Test
  void staysQuietWhenNothingIsChosenOrThereIsRoom() {
    notifier.update(SNAPSHOT, true, settings, null);
    when(settings.memoryUsageWarningSoundEnabled()).thenReturn(true);
    notifier.update(SNAPSHOT, false, settings, null);

    verifyNoInteractions(tray, pushy, sound);
  }

  @Test
  void repeatsOnlyAfterUseHasDropped() {
    when(settings.memoryUsageWarningSoundEnabled()).thenReturn(true);

    notifier.update(SNAPSHOT, true, settings, null);
    notifier.update(SNAPSHOT, true, settings, null);
    verify(sound).play();

    notifier.update(SNAPSHOT, false, settings, null);
    notifier.update(SNAPSHOT, true, settings, null);
    verify(sound, times(2)).play();
  }
}

package cafe.woden.ircclient.notify.sound;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cafe.woden.ircclient.config.api.InstalledPluginsPort;
import cafe.woden.ircclient.model.BuiltInSound;
import cafe.woden.ircclient.notify.api.sound.NotificationSoundSettings;
import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class NotificationSoundServiceSettingsTest {

  private static final NotificationSoundSettings ON =
      new NotificationSoundSettings(true, BuiltInSound.NOTIF_1.name(), false, null);
  private static final NotificationSoundSettings OFF =
      new NotificationSoundSettings(false, BuiltInSound.NOTIF_1.name(), false, null);

  private final NotificationSoundSettingsBus bus = new NotificationSoundSettingsBus(null);
  private final CountingExecutor executor = new CountingExecutor();
  private final NotificationSoundService service =
      new NotificationSoundService(bus, null, executor, (InstalledPluginsPort) null);

  @Test
  void turningSoundsOffAndOnTakesEffectImmediately() {
    bus.set(OFF);
    service.play();
    assertEquals(0, executor.submitted);

    bus.set(ON);
    service.play();
    assertEquals(1, executor.submitted);
  }

  @Test
  void aMissingValueKeepsThePreviousSettings() {
    bus.set(OFF);
    bus.set(null);

    service.play();

    assertEquals(0, executor.submitted);
  }

  @Test
  void settingsAreIgnoredAfterShutdown() {
    bus.set(OFF);
    service.shutdown();
    bus.set(ON);

    service.play();

    assertEquals(0, executor.submitted);
  }

  /** Counts playback requests without playing anything. */
  private static final class CountingExecutor extends AbstractExecutorService {
    private int submitted;

    @Override
    public void execute(Runnable command) {
      submitted++;
    }

    @Override
    public void shutdown() {}

    @Override
    public List<Runnable> shutdownNow() {
      return List.of();
    }

    @Override
    public boolean isShutdown() {
      return false;
    }

    @Override
    public boolean isTerminated() {
      return false;
    }

    @Override
    public boolean awaitTermination(long timeout, TimeUnit unit) {
      return true;
    }
  }
}

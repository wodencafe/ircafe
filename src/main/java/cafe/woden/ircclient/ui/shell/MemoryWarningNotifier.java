package cafe.woden.ircclient.ui.shell;

import cafe.woden.ircclient.model.IrcEventNotificationRule;
import cafe.woden.ircclient.notify.api.NotificationSoundPort;
import cafe.woden.ircclient.notify.api.PushyNotificationPort;
import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.settings.UiSettings;
import cafe.woden.ircclient.ui.tray.TrayNotificationService;
import java.util.Objects;
import javax.swing.JComponent;
import javax.swing.JToolTip;
import javax.swing.Popup;
import javax.swing.PopupFactory;
import javax.swing.Timer;

/** Warns, in the ways the user chose, when the heap is nearly full. */
final class MemoryWarningNotifier {

  private static final long COOLDOWN_MS = 120_000L;

  private final UiMessages messages;
  private final TrayNotificationService trayNotificationService;
  private final PushyNotificationPort pushyNotificationService;
  private final NotificationSoundPort notificationSoundService;
  private Popup tooltipPopup;
  private Timer tooltipHideTimer;
  private long lastWarningAtMs;
  private boolean thresholdActive;

  /** The services may be null, which turns that kind of warning off. */
  MemoryWarningNotifier(
      UiMessages messages,
      TrayNotificationService trayNotificationService,
      PushyNotificationPort pushyNotificationService,
      NotificationSoundPort notificationSoundService) {
    this.messages = Objects.requireNonNull(messages, "messages");
    this.trayNotificationService = trayNotificationService;
    this.pushyNotificationService = pushyNotificationService;
    this.notificationSoundService = notificationSoundService;
  }

  /** Warns if the heap has become nearly full, repeating only after a cooldown. */
  void update(
      MemorySnapshot snapshot, boolean nearMax, UiSettings currentSettings, JComponent anchor) {
    if (!nearMax) {
      thresholdActive = false;
      hideTooltip();
      return;
    }

    long now = System.currentTimeMillis();
    if (thresholdActive && (now - lastWarningAtMs) < COOLDOWN_MS) {
      return;
    }
    thresholdActive = true;
    lastWarningAtMs = now;

    String message =
        message(
            "app.menu.memory.warning.message",
            MemorySnapshot.toMib(snapshot.usedBytes()),
            MemorySnapshot.toMib(snapshot.maxBytes()),
            snapshot.usageText());

    boolean tooltipEnabled =
        currentSettings == null || currentSettings.memoryUsageWarningTooltipEnabled();
    boolean toastEnabled =
        currentSettings != null && currentSettings.memoryUsageWarningToastEnabled();
    boolean pushyEnabled =
        currentSettings != null && currentSettings.memoryUsageWarningPushyEnabled();
    boolean soundEnabled =
        currentSettings != null && currentSettings.memoryUsageWarningSoundEnabled();

    if (tooltipEnabled) {
      showTooltip(anchor, message);
    }
    if (toastEnabled && trayNotificationService != null) {
      trayNotificationService.notifyCustom(
          "local",
          "status",
          message("app.menu.memory.warning.title"),
          message,
          true,
          false,
          IrcEventNotificationRule.FocusScope.ANY,
          false,
          null,
          false,
          null);
    }
    if (pushyEnabled && pushyNotificationService != null) {
      pushyNotificationService.notifyEvent(
          IrcEventNotificationRule.EventType.NOTICE_RECEIVED,
          "local",
          "status",
          "ircafe",
          false,
          message("app.menu.memory.warning.title"),
          message);
    }
    if (soundEnabled && notificationSoundService != null) {
      notificationSoundService.play();
    }
  }

  private void showTooltip(JComponent anchor, String text) {
    if (anchor == null || !anchor.isShowing()) return;
    hideTooltip();

    JToolTip tip = new JToolTip();
    tip.setTipText(text);
    java.awt.Point p = anchor.getLocationOnScreen();
    int x = p.x + Math.max(4, anchor.getWidth() / 2 - 140);
    int y = p.y + anchor.getHeight() + 6;
    tooltipPopup = PopupFactory.getSharedInstance().getPopup(anchor, tip, x, y);
    tooltipPopup.show();

    if (tooltipHideTimer == null) {
      tooltipHideTimer =
          new Timer(
              4500,
              e -> {
                hideTooltip();
                if (tooltipHideTimer != null) tooltipHideTimer.stop();
              });
      tooltipHideTimer.setRepeats(false);
    }
    tooltipHideTimer.restart();
  }

  void hideTooltip() {
    if (tooltipHideTimer != null) {
      tooltipHideTimer.stop();
    }
    if (tooltipPopup != null) {
      try {
        tooltipPopup.hide();
      } catch (Exception ignored) {
        // The popup may already be gone.
      }
      tooltipPopup = null;
    }
  }

  private String message(String code, Object... args) {
    return messages.text(code, args);
  }
}

package cafe.woden.ircclient.ui.channellist;

import static cafe.woden.ircclient.ui.channellist.ChannelListWidgets.ACTION_ICON_SIZE;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.Objects;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.Timer;

/** Shows on a button that the search it started is running, and briefly that it finished. */
final class SearchButtonActivity {

  private enum State {
    IDLE,
    SPINNER,
    CONFIRMED
  }

  private final JButton button;
  private final Icon idleIcon;
  private final Icon idleDisabledIcon;
  private final Icon activityIcon = new ActivityIcon();
  private final Timer timer = new Timer(33, e -> onTick());
  private State state = State.IDLE;
  private int spinnerAngleDeg;
  private long confirmedStartMs;
  private float confirmedAlpha = 1f;

  /** Uses the button's current icons whenever there is no activity to show. */
  SearchButtonActivity(JButton button) {
    this.button = Objects.requireNonNull(button, "button");
    idleIcon = button.getIcon();
    idleDisabledIcon = button.getDisabledIcon();
  }

  boolean isIdle() {
    return state == State.IDLE;
  }

  boolean isRunning() {
    return state == State.SPINNER;
  }

  /** Spins until {@link #finish()} or {@link #reset()}. */
  void start() {
    if (state == State.SPINNER) return;
    state = State.SPINNER;
    spinnerAngleDeg = 0;
    applyActivityIcon();
    if (!timer.isRunning()) {
      timer.start();
    }
  }

  /** Shows a green dot that fades away. */
  void finish() {
    state = State.CONFIRMED;
    confirmedStartMs = System.currentTimeMillis();
    confirmedAlpha = 1f;
    applyActivityIcon();
    if (!timer.isRunning()) {
      timer.start();
    }
  }

  private void applyActivityIcon() {
    button.setIcon(activityIcon);
    button.setDisabledIcon(activityIcon);
    repaintIfSized(button);
  }

  private void onTick() {
    if (state == State.SPINNER) {
      spinnerAngleDeg += 18;
      if (spinnerAngleDeg >= 360) {
        spinnerAngleDeg -= 360;
      }
      repaintIfSized(button);
      return;
    }

    if (state == State.CONFIRMED) {
      long elapsed = Math.max(0L, System.currentTimeMillis() - confirmedStartMs);
      if (elapsed <= 200L) {
        confirmedAlpha = 1f;
      } else {
        float p = Math.min(1f, (float) (elapsed - 200L) / 900f);
        confirmedAlpha = 1f - p;
        if (p >= 1f) {
          reset();
          return;
        }
      }
      repaintIfSized(button);
      return;
    }

    if (timer.isRunning()) {
      timer.stop();
    }
  }

  /** Goes straight back to the normal icon. */
  void reset() {
    state = State.IDLE;
    spinnerAngleDeg = 0;
    confirmedStartMs = 0L;
    confirmedAlpha = 1f;
    if (timer.isRunning()) {
      timer.stop();
    }
    button.setIcon(idleIcon);
    button.setDisabledIcon(idleDisabledIcon);
    repaintIfSized(button);
  }

  static void repaintIfSized(JComponent component) {
    if (component == null) return;
    if (component.getWidth() <= 0 || component.getHeight() <= 0) return;
    component.repaint();
  }

  private final class ActivityIcon implements Icon {
    @Override
    public int getIconWidth() {
      return ACTION_ICON_SIZE;
    }

    @Override
    public int getIconHeight() {
      return ACTION_ICON_SIZE;
    }

    @Override
    public void paintIcon(Component c, Graphics g, int x, int y) {
      Graphics2D g2 = (Graphics2D) g.create();
      try {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int size = Math.max(8, ACTION_ICON_SIZE - 4);
        int px = x + (ACTION_ICON_SIZE - size) / 2;
        int py = y + (ACTION_ICON_SIZE - size) / 2;

        if (state == State.SPINNER) {
          Color spinnerColor =
              c != null && c.getForeground() != null ? c.getForeground() : Color.GRAY;
          g2.setColor(spinnerColor);
          g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
          g2.drawArc(px, py, size, size, spinnerAngleDeg, 270);
          return;
        }

        if (state == State.CONFIRMED) {
          g2.setComposite(
              AlphaComposite.getInstance(
                  AlphaComposite.SRC_OVER, Math.max(0f, Math.min(1f, confirmedAlpha))));
          g2.setColor(new Color(0x2ecc71));
          g2.fillOval(px, py, size, size);
        }
      } finally {
        g2.dispose();
      }
    }
  }
}

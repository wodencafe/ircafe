package cafe.woden.ircclient.ui.channellist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class SearchButtonActivityTest {

  @Test
  void restoresTheButtonsOwnIconsWhenReset() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          Icon idle = new ImageIcon();
          Icon idleDisabled = new ImageIcon();
          JButton button = new JButton(idle);
          button.setDisabledIcon(idleDisabled);
          SearchButtonActivity activity = new SearchButtonActivity(button);
          assertTrue(activity.isIdle());

          activity.start();
          assertTrue(activity.isRunning());
          assertNotSame(idle, button.getIcon());
          assertSame(button.getIcon(), button.getDisabledIcon());

          activity.finish();
          assertFalse(activity.isRunning());
          assertFalse(activity.isIdle());

          activity.reset();
          assertTrue(activity.isIdle());
          assertSame(idle, button.getIcon());
          assertSame(idleDisabled, button.getDisabledIcon());
        });
  }

  @Test
  void repaintsOnlyButtonsThatHaveASize() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          TrackingButton button = new TrackingButton();
          int before = button.repaintCount;
          SearchButtonActivity.repaintIfSized(button);
          assertEquals(before, button.repaintCount);

          button.setSize(28, 28);
          before = button.repaintCount;
          SearchButtonActivity.repaintIfSized(button);
          assertEquals(before + 1, button.repaintCount);
        });
  }

  private static final class TrackingButton extends JButton {
    private int repaintCount;

    @Override
    public void repaint() {
      repaintCount++;
    }
  }
}

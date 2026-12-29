package cafe.woden.ircclient.ui.shell;

import cafe.woden.ircclient.config.properties.UiProperties;
import cafe.woden.ircclient.ui.docking.DockingTuner;
import io.github.andrewauclair.moderndocking.Dockable;
import io.github.andrewauclair.moderndocking.DockingRegion;
import io.github.andrewauclair.moderndocking.app.Docking;
import java.awt.Component;
import java.awt.Window;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/** Puts the chat, server and user docks back in place when the user asks from the menu. */
final class SideDockLayout {

  // ModernDocking takes a divider location, measured from the left edge. For a dock on the right
  // that is the share of the width left for the chat, not the share the dock gets.
  private static final double STARTUP_SERVER_DIVIDER = 0.22;
  private static final double STARTUP_USERS_DIVIDER = 0.82;
  private static final int DEFAULT_SERVER_DOCK_WIDTH_PX = 280;
  private static final int DEFAULT_USERS_DOCK_WIDTH_PX = 240;

  private final Dockable chat;
  private final Dockable serverTree;
  private final Dockable users;
  private final int configuredServerWidthPx;
  private final int configuredUsersWidthPx;
  private final Consumer<Window> refreshAppearance;

  /**
   * @param uiProps the configured side dock widths, or null to use the defaults
   * @param refreshAppearance restyles the docks of a window after a full reset
   */
  SideDockLayout(
      Dockable chat,
      Dockable serverTree,
      Dockable users,
      UiProperties uiProps,
      Consumer<Window> refreshAppearance) {
    this.chat = chat;
    this.serverTree = serverTree;
    this.users = users;
    UiProperties.Layout layout = uiProps != null ? uiProps.layout() : null;
    this.configuredServerWidthPx =
        clampWidthPx(layout != null ? layout.serverDockWidthPx() : DEFAULT_SERVER_DOCK_WIDTH_PX);
    this.configuredUsersWidthPx =
        clampWidthPx(layout != null ? layout.userDockWidthPx() : DEFAULT_USERS_DOCK_WIDTH_PX);
    this.refreshAppearance = refreshAppearance;
  }

  /** Shows the server dock again if it was closed, or brings it to the front. */
  void showServers(Window root) {
    showSideDock(root, serverTree, DockingRegion.WEST, configuredServerWidthPx);
  }

  /** Shows the user dock again if it was closed, or brings it to the front. */
  void showUsers(Window root) {
    showSideDock(root, users, DockingRegion.EAST, configuredUsersWidthPx);
  }

  private void showSideDock(Window root, Dockable dockable, DockingRegion region, int widthPx) {
    if (root == null) return;

    // If it's already visible somewhere (tabbed or floating), just bring it forward.
    if (!isDetached(dockable)) {
      bringToFront(dockable);
      return;
    }

    // Ensure the chat dock exists as an anchor.
    if (isDetached(chat)) {
      dock(chat, root);
    }
    dock(dockable, region, dividerFor(root, region, widthPx));

    // After docking, apply our split-pane sizing/lock logic.
    SwingUtilities.invokeLater(() -> applyConfiguredWidths(root));
  }

  /** Brings the chat dock back, keeping the side docks that are open and their widths. */
  void restoreMainView(Window root) {
    if (root == null) return;

    if (!isDetached(chat) && Docking.isDocked(chat)) {
      display(chat);
      bringToFront(chat);
      return;
    }

    boolean hadServerDock = Docking.isDocked(serverTree);
    boolean hadUsersDock = Docking.isDocked(users);
    int serverWidthPx =
        hadServerDock
            ? currentWidthPx(serverTree, configuredServerWidthPx)
            : configuredServerWidthPx;
    int usersWidthPx =
        hadUsersDock ? currentWidthPx(users, configuredUsersWidthPx) : configuredUsersWidthPx;

    undock(serverTree);
    undock(users);
    dock(chat, root);
    display(chat);

    if (hadServerDock) {
      dock(serverTree, DockingRegion.WEST, dividerFor(root, DockingRegion.WEST, serverWidthPx));
    }
    if (hadUsersDock) {
      dock(users, DockingRegion.EAST, dividerFor(root, DockingRegion.EAST, usersWidthPx));
    }
    if (hadServerDock) display(serverTree);
    if (hadUsersDock) {
      display(users);
      SwingUtilities.invokeLater(() -> holdUsersWidth(root, usersWidthPx));
    }

    bringToFront(chat);
  }

  /** Puts chat in the center, servers on the left and users on the right, as on first start. */
  void resetToStartup(Window root) {
    if (root == null) return;

    // First dock must be chat-to-root (same anchor style as startup).
    dock(chat, root);
    display(chat);

    // Force a fresh side-dock arrangement so stale split geometry doesn't leak into reset.
    undock(serverTree);
    undock(users);
    dock(serverTree, DockingRegion.WEST, STARTUP_SERVER_DIVIDER);
    dock(users, DockingRegion.EAST, STARTUP_USERS_DIVIDER);
    display(serverTree);
    display(users);

    SwingUtilities.invokeLater(
        () -> {
          // ModernDocking may rebuild split panes over several EDT ticks.
          if (!applyConfiguredWidths(root)) {
            repeatUntil(110, 10, () -> applyConfiguredWidths(root));
          }
          refreshAppearance.accept(root);
        });
    bringToFront(chat);
  }

  /** Nudges the side docks to their configured widths, then locks the dividers. */
  private boolean applyConfiguredWidths(Window root) {
    Component servers = (Component) serverTree;
    Component userList = (Component) users;
    boolean west = DockingTuner.applyInitialWestDockWidth(root, servers, configuredServerWidthPx);
    boolean east = DockingTuner.applyInitialEastDockWidth(root, userList, configuredUsersWidthPx);
    DockingTuner.lockWestDockWidth(root, servers, configuredServerWidthPx);
    DockingTuner.lockEastDockWidth(root, userList, configuredUsersWidthPx);
    return west && east;
  }

  private void holdUsersWidth(Window root, int widthPx) {
    Component userList = (Component) users;
    Runnable apply =
        () -> {
          DockingTuner.applyInitialEastDockWidth(root, userList, widthPx);
          DockingTuner.lockEastDockWidth(root, userList, widthPx);
        };
    apply.run();
    repeatUntil(
        120,
        6,
        () -> {
          apply.run();
          return Math.abs(currentWidthPx(users, widthPx) - widthPx) <= 8;
        });
  }

  /** Runs a step on the EDT at intervals until it reports success or runs out of attempts. */
  private static void repeatUntil(int intervalMs, int maxAttempts, BooleanSupplier step) {
    int[] attempts = {0};
    Timer timer = new Timer(intervalMs, null);
    timer.addActionListener(
        e -> {
          attempts[0]++;
          if (step.getAsBoolean() || attempts[0] >= maxAttempts) {
            timer.stop();
          }
        });
    timer.start();
  }

  private static double dividerFor(Window root, DockingRegion region, int widthPx) {
    boolean east = region == DockingRegion.EAST;
    // Without a window size yet, use the startup proportions.
    if (root.getWidth() <= 1) return east ? STARTUP_USERS_DIVIDER : STARTUP_SERVER_DIVIDER;

    double share = Math.max(0.05, Math.min(0.45, widthPx / (double) root.getWidth()));
    return east ? 1.0 - share : share;
  }

  private static int currentWidthPx(Dockable dockable, int fallbackPx) {
    if (!(dockable instanceof Component component)) return fallbackPx;
    int width = component.getWidth();
    if (width <= 0) width = component.getPreferredSize().width;
    if (width <= 0 && component.getParent() != null) width = component.getParent().getWidth();
    return width > 0 ? clampWidthPx(width) : fallbackPx;
  }

  private static int clampWidthPx(int widthPx) {
    return Math.max(120, Math.min(1200, widthPx));
  }

  private static void dock(Dockable dockable, Window root) {
    dockRegistering(dockable, () -> Docking.dock(dockable, root));
  }

  private void dock(Dockable dockable, DockingRegion region, double divider) {
    dockRegistering(dockable, () -> Docking.dock(dockable, chat, region, divider));
  }

  /** Docks, trying once more after registering the dockable in case that was missing. */
  private static void dockRegistering(Dockable dockable, Runnable dock) {
    try {
      dock.run();
      return;
    } catch (Exception ignored) {
      // Fall through and try again after ensuring registration.
    }

    try {
      Docking.registerDockable(dockable);
    } catch (Exception ignored) {
      // It may already be registered; docking below reports a real problem.
    }
    dock.run();
  }

  private static void undock(Dockable dockable) {
    try {
      if (Docking.isDocked(dockable)) {
        Docking.undock(dockable);
      }
    } catch (Exception ignored) {
      // Leave it where it is if it cannot be undocked.
    }
  }

  private static void display(Dockable dockable) {
    try {
      Docking.display(dockable);
    } catch (Exception ignored) {
      // Showing it is best effort; the layout still works without it.
    }
  }

  private static boolean isDetached(Dockable dockable) {
    if (!(dockable instanceof Component c)) return true;
    return SwingUtilities.getWindowAncestor(c) == null;
  }

  private static void bringToFront(Dockable dockable) {
    if (!(dockable instanceof Component c)) return;
    Window w = SwingUtilities.getWindowAncestor(c);
    if (w != null) {
      w.toFront();
      w.requestFocus();
    }
    c.requestFocusInWindow();
  }
}

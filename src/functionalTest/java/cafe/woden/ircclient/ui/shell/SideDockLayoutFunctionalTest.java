package cafe.woden.ircclient.ui.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.config.properties.UiProperties;
import io.github.andrewauclair.moderndocking.Dockable;
import io.github.andrewauclair.moderndocking.DockingRegion;
import io.github.andrewauclair.moderndocking.app.Docking;
import io.github.andrewauclair.moderndocking.app.RootDockingPanel;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Closes and moves docks in a real window, then puts them back. */
class SideDockLayoutFunctionalTest {

  private static final long TIMEOUT_MS = 15_000;
  private static final int SERVER_WIDTH = 300;
  private static final int USERS_WIDTH = 200;

  private final List<Window> restyled = new ArrayList<>();
  private JFrame frame;
  private Dock chat;
  private Dock servers;
  private Dock users;
  private SideDockLayout layout;

  @BeforeEach
  void setUp() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless());
    UiProperties properties = mock(UiProperties.class);
    when(properties.layout()).thenReturn(new UiProperties.Layout(SERVER_WIDTH, USERS_WIDTH, false));
    onEdt(
        () -> {
          frame = new JFrame("Dock layout test");
          Docking.initialize(frame);
          frame.add(new RootDockingPanel(frame));
          chat = new Dock("chat");
          servers = new Dock("servers");
          users = new Dock("users");
          Docking.registerDockable(chat);
          Docking.registerDockable(servers);
          Docking.registerDockable(users);
          Docking.dock(chat, frame);
          frame.setSize(1200, 600);
          frame.setVisible(true);
          layout = new SideDockLayout(chat, servers, users, properties, restyled::add);
          return null;
        });
    await(chat::isShowing);
  }

  @AfterEach
  void tearDown() throws Exception {
    if (frame == null) return;
    onEdt(
        () -> {
          Docking.uninitialize();
          frame.dispose();
          return null;
        });
  }

  @Test
  void resetPutsMovedAndClosedDocksBackAtTheirConfiguredWidths() throws Exception {
    run(() -> Docking.dock(servers, chat, DockingRegion.SOUTH, 0.5));

    run(() -> layout.resetToStartup(frame));

    awaitWidths(SERVER_WIDTH, USERS_WIDTH);
    assertInOrder();
    assertEquals(List.of(frame), onEdt(() -> List.copyOf(restyled)));
  }

  @Test
  void closedSideDocksComeBackAtTheirConfiguredWidths() throws Exception {
    run(() -> layout.showServers(frame));
    awaitWidth(servers, SERVER_WIDTH);
    run(() -> layout.showUsers(frame));

    awaitWidths(SERVER_WIDTH, USERS_WIDTH);
    assertInOrder();
  }

  @Test
  void sideDockComesBackWithTheChatWhenBothAreClosed() throws Exception {
    run(() -> Docking.undock(chat));

    run(() -> layout.showServers(frame));

    awaitWidth(servers, SERVER_WIDTH);
    await(() -> chat.isShowing() && left(servers) < left(chat));
  }

  @Test
  void openSideDockStaysWhereItIs() throws Exception {
    run(() -> Docking.dock(users, chat, DockingRegion.WEST, 0.4));
    // The divider moves to its place a little after the dock appears.
    awaitWidth(users, (int) (frame.getContentPane().getWidth() * 0.4));
    int width = onEdt(users::getWidth);

    run(() -> layout.showUsers(frame));
    Thread.sleep(300);

    assertEquals(width, onEdt(users::getWidth));
    assertTrue(onEdt(() -> left(users) < left(chat)));
  }

  @Test
  void chatComesBackBetweenTheOpenSideDocks() throws Exception {
    run(() -> layout.resetToStartup(frame));
    awaitWidths(SERVER_WIDTH, USERS_WIDTH);
    run(() -> Docking.undock(chat));
    run(() -> Docking.undock(users));

    run(() -> layout.restoreMainView(frame));

    await(() -> chat.isShowing() && servers.isShowing() && left(servers) < left(chat));
    assertFalse(onEdt(() -> Docking.isDocked(users)));
  }

  @Test
  void chatComesBackWithoutChangingTheUserDocksWidth() throws Exception {
    run(() -> Docking.dock(users, chat, DockingRegion.EAST, 0.7));
    run(() -> Docking.undock(chat));
    run(() -> Docking.dock(servers, users, DockingRegion.WEST, 0.75));
    await(() -> users.isShowing() && servers.isShowing() && users.getWidth() < 400);
    int width = onEdt(users::getWidth);

    run(() -> layout.restoreMainView(frame));

    awaitWidth(users, width);
    assertInOrder();
  }

  @Test
  void doesNothingWithoutAWindow() throws Exception {
    run(() -> layout.resetToStartup(null));
    run(() -> layout.restoreMainView(null));
    run(() -> layout.showServers(null));

    assertFalse(onEdt(() -> Docking.isDocked(servers)));
  }

  private void awaitWidths(int serverWidth, int usersWidth) throws Exception {
    awaitWidth(servers, serverWidth);
    awaitWidth(users, usersWidth);
  }

  private static void awaitWidth(Dock dock, int width) throws Exception {
    await(() -> dock.isShowing() && Math.abs(dock.getWidth() - width) <= 12);
  }

  private void assertInOrder() throws Exception {
    assertTrue(onEdt(() -> left(servers) < left(chat) && left(chat) < left(users)));
  }

  private static int left(Dock dock) {
    return dock.getLocationOnScreen().x;
  }

  private static void run(Runnable action) throws Exception {
    onEdt(
        () -> {
          action.run();
          return null;
        });
  }

  private static void await(Callable<Boolean> condition) throws Exception {
    long deadline = System.nanoTime() + TIMEOUT_MS * 1_000_000;
    while (!onEdt(condition)) {
      assertTrue(System.nanoTime() < deadline, "Timed out waiting for the docks");
      Thread.sleep(20);
    }
  }

  private static <T> T onEdt(Callable<T> action) throws Exception {
    FutureTask<T> task = new FutureTask<>(action);
    SwingUtilities.invokeLater(task);
    return task.get();
  }

  private static final class Dock extends JPanel implements Dockable {
    private final String id;

    private Dock(String id) {
      this.id = id;
      setPreferredSize(new Dimension(150, 150));
    }

    @Override
    public String getPersistentID() {
      return id;
    }

    @Override
    public String getTabText() {
      return id;
    }
  }
}

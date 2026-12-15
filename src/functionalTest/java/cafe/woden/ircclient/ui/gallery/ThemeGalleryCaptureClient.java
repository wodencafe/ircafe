package cafe.woden.ircclient.ui.gallery;

import cafe.woden.ircclient.IrcSwingApp;
import cafe.woden.ircclient.app.api.ConnectionState;
import cafe.woden.ircclient.app.api.PresenceEvent;
import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.irc.IrcEvent.AwayState;
import cafe.woden.ircclient.irc.IrcEvent.NickInfo;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.testutil.SwingComponentSnapshotSupport;
import cafe.woden.ircclient.ui.ignore.IgnoreListDialog;
import cafe.woden.ircclient.ui.nickcolors.NickColorOverridesDialog;
import cafe.woden.ircclient.ui.servers.ServerDialogs;
import cafe.woden.ircclient.ui.settings.PreferencesDialog;
import cafe.woden.ircclient.ui.settings.UiSettings;
import cafe.woden.ircclient.ui.settings.UiSettingsBus;
import cafe.woden.ircclient.ui.settings.theme.ThemeIdUtils;
import cafe.woden.ircclient.ui.settings.theme.ThemeManager;
import cafe.woden.ircclient.ui.settings.theme.ThemeSelectionDialog;
import cafe.woden.ircclient.ui.shell.MainFrame;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Frame;
import java.awt.Graphics2D;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import javax.swing.JDialog;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.MenuSelectionManager;
import javax.swing.RootPaneContainer;
import javax.swing.SwingUtilities;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Test-only client that boots the real application against a throwaway profile and writes a PNG of
 * every reachable page for each requested theme.
 *
 * <p>Run it through the {@code themeGallery} Gradle task, under a desktop session or {@code
 * xvfb-run}. Nothing connects to IRC: the scene is staged through {@link UiPort}.
 */
public final class ThemeGalleryCaptureClient {
  private static final String SERVER_ID = "gallery";
  private static final String NICK = "galleryuser";
  private static final String CHANNEL = "#ircafe";
  private static final String DEFAULT_THEMES =
      "nimbus-dark,nimbus-dark-amber,nimbus-dark-blue,nimbus-dark-violet,"
          + "nimbus-dark-green,nimbus-dark-orange,nimbus-dark-magenta";
  private static final Duration WINDOW_TIMEOUT = Duration.ofSeconds(15);
  private static final Duration RUN_TIMEOUT = Duration.ofMinutes(20);
  private static final int SCROLL_OVERFLOW_SLACK_PX = 24;

  private final Path outputDir;
  private final List<String> sceneFilters;
  private final Map<String, List<String>> manifest = new LinkedHashMap<>();
  private final Map<String, List<String>> auditFindings = new LinkedHashMap<>();

  private MainFrame frame;
  private UiPort ui;
  private ThemeManager themeManager;
  private UiSettingsBus settingsBus;
  private ConfigurableApplicationContext context;

  private ThemeGalleryCaptureClient(Path outputDir, List<String> sceneFilters) {
    this.outputDir = outputDir;
    this.sceneFilters = sceneFilters;
  }

  public static void main(String[] args) throws Exception {
    Path outputDir =
        Path.of(System.getProperty("themeGallery.outputDir", "build/theme-gallery"))
            .toAbsolutePath()
            .normalize();
    List<String> themes = csv(System.getProperty("themeGallery.themes", DEFAULT_THEMES));
    List<String> scenes = csv(System.getProperty("themeGallery.scenes", ""));

    // Never touch the real profile: config, logs and plugins all resolve under this directory.
    Path profile = outputDir.resolve(".profile");
    deleteRecursively(profile);
    Path home = Files.createDirectories(profile.resolve("home"));
    Path runtimeConfig = profile.resolve("ircafe.yml");
    Files.writeString(runtimeConfig, runtimeConfigYaml(themes.getFirst()));
    System.setProperty("user.home", home.toString());
    System.setProperty("ircafe.runtime-config", runtimeConfig.toString());
    System.setProperty("java.awt.headless", "false");
    System.setProperty("swing.volatileImageBufferEnabled", "false");

    startWatchdog(RUN_TIMEOUT, "Theme gallery capture exceeded its time budget.");
    int exit = 0;
    ThemeGalleryCaptureClient client = new ThemeGalleryCaptureClient(outputDir, scenes);
    try {
      client.start(args);
      for (String theme : themes) {
        client.captureTheme(theme);
      }
      client.writeIndex();
      client.writeAuditSummary();
      System.out.println("Theme gallery written to " + outputDir);
    } catch (Throwable failure) {
      failure.printStackTrace();
      exit = 1;
    }
    // The app keeps non-daemon workers alive; a stuck shutdown hook must not hang the task.
    startWatchdog(Duration.ofSeconds(20), "Shutdown did not finish; halting.");
    System.exit(exit);
  }

  private void start(String[] args) throws Exception {
    context = new SpringApplicationBuilder(IrcSwingApp.class).headless(false).run(args);
    frame = awaitMainFrame();
    ui = context.getBean(UiPort.class);
    themeManager = context.getBean(ThemeManager.class);
    settingsBus = context.getBean(UiSettingsBus.class);
    onEdt(
        () -> {
          frame.setSize(1280, 820);
          frame.validate();
        });
    onEdt(this::stageScene);
    settle(600);
  }

  private void captureTheme(String themeId) throws Exception {
    String theme = ThemeIdUtils.normalizeThemeId(themeId);
    System.out.println("== " + theme);
    onEdt(
        () -> {
          UiSettings current = settingsBus.get();
          // Dialogs restore the committed theme when they close, so commit it first.
          if (current != null) settingsBus.set(current.withTheme(theme));
          themeManager.applyTheme(theme);
        });
    settle(900);

    runAudit(theme);
    showChannel();
    captureWindow(theme, "main-channel", frame);
    captureMenus(theme);
    captureViews(theme);
    showChannel();

    dialogScene(theme, "preferences", true, () -> bean(PreferencesDialog.class).open(frame));
    dialogScene(theme, "servers", true, () -> bean(ServerDialogs.class).openManageServers(frame));
    dialogScene(theme, "server-add", true, () -> bean(ServerDialogs.class).openAddServer(frame));
    dialogScene(
        theme,
        "server-edit",
        true,
        () -> bean(ServerDialogs.class).openEditServer(frame, SERVER_ID));
    dialogScene(theme, "theme-selector", true, () -> bean(ThemeSelectionDialog.class).open(frame));
    dialogScene(theme, "nick-colors", true, () -> bean(NickColorOverridesDialog.class).open(frame));
    dialogScene(
        theme, "ignore-lists", true, () -> bean(IgnoreListDialog.class).open(frame, SERVER_ID));
    dialogScene(
        theme,
        "widgets",
        false,
        () -> showGalleryDialog("Widgets", ThemeGalleryWidgetPanel.buildWidgets()));
    dialogScene(
        theme,
        "palette",
        false,
        () -> showGalleryDialog("Palette", ThemeGalleryWidgetPanel.buildPalette()));
  }

  /** Writes the measured widget colours for the installed theme and reports weak spots. */
  private void runAudit(String theme) throws Exception {
    if (!wants("audit")) return;
    ThemeGalleryAudit.Report report = onEdtCall(ThemeGalleryAudit::run);
    Path file = outputDir.resolve(theme).resolve("audit.txt");
    Files.createDirectories(file.getParent());
    Files.writeString(file, report.text(theme));
    List<String> findings = report.findings();
    auditFindings.put(theme, findings);
    System.out.println(
        "  audit: " + findings.size() + " finding(s) -> " + outputDir.relativize(file));
    for (String finding : findings) System.out.println("    " + finding);
  }

  /** Selecting a target makes the app reload its (empty) roster, so restage the nick list. */
  private void showChannel() throws Exception {
    TargetRef channel = new TargetRef(SERVER_ID, CHANNEL);
    selectTarget(channel);
    onEdt(
        () -> {
          ui.setUsersChannel(channel);
          ui.setUsersNicks(
              List.of(
                  new NickInfo("alice", "@", "alice@user/alice"),
                  new NickInfo("bob_away", "+", "bob@example.invalid", AwayState.AWAY),
                  new NickInfo("carol", "+", "carol@example.invalid"),
                  new NickInfo("dave", "", "dave@example.invalid"),
                  new NickInfo("erin", "", "erin@example.invalid"),
                  new NickInfo("frank", "", "frank@example.invalid", AwayState.AWAY),
                  new NickInfo("grace", "", "grace@example.invalid"),
                  new NickInfo(NICK, "", "gallery@example.invalid")));
          ui.setStatusBarChannel(CHANNEL);
          ui.setStatusBarCounts(8, 1);
          ui.setStatusBarServer("gallery (staged)");
        });
    settle(250);
  }

  private void stageScene() {
    TargetRef channel = new TargetRef(SERVER_ID, CHANNEL);
    TargetRef java = new TargetRef(SERVER_ID, "#java");
    TargetRef linux = new TargetRef(SERVER_ID, "#linux");
    TargetRef query = new TargetRef(SERVER_ID, "alice");

    ui.setServerDesiredOnline(SERVER_ID, true);
    ui.setServerConnectionState(SERVER_ID, ConnectionState.CONNECTED);
    ui.setChatCurrentNick(SERVER_ID, NICK);
    for (TargetRef target : List.of(channel, java, linux, query)) {
      ui.ensureTargetExists(target);
    }
    ui.setChannelTopic(channel, "IRCafe theme gallery | https://example.invalid/docs | be kind");

    ui.appendStatus(channel, "(server)", "Now talking in " + CHANNEL);
    ui.appendPresence(channel, PresenceEvent.join("alice", "alice@user/alice"));
    ui.appendChat(channel, "alice", "Morning all. Has anyone tried the new dark themes yet?");
    ui.appendChat(channel, "bob", "Yes, the tinted ones look good on my laptop.");
    ui.appendChat(channel, NICK, "Screenshots are coming from the gallery harness.", true);
    ui.appendAction(channel, "carol", "waves from the build server");
    ui.appendChat(channel, "dave", NICK + ": can you check the contrast on disabled fields?");
    ui.appendNotice(channel, "ChanServ", "This channel is logged. See the topic for details.");
    ui.appendChat(
        channel,
        "erin",
        "mIRC colours: \u0002bold\u0002 \u000304red\u0003 \u000303green\u0003 \u000312blue\u0003"
            + " \u000308yellow\u0003 \u000313pink\u0003 \u001Funderline\u001F plain");
    ui.appendChat(channel, "erin", mircPaletteLine());
    ui.appendChat(channel, "frank", "Link colour check: https://example.invalid/some/page");
    ui.appendSpoilerChat(channel, "grace", "this line is hidden behind a spoiler");
    ui.appendPresence(channel, PresenceEvent.nick("bob", "bob_away"));
    ui.appendPresence(channel, PresenceEvent.part("heidi", "bye for now"));
    ui.appendPresence(channel, PresenceEvent.quit("ivan", "Ping timeout: 240 seconds"));
    ui.appendError(channel, "(error)", "Cannot send to channel: sample error line");
    ui.appendStatus(channel, "(mode)", "ChanServ sets mode +o alice");
    ui.appendChat(channel, "alice", "A longer line so wrapping is visible. ".repeat(4).trim());

    ui.appendChat(java, "judy", "Unread message in another channel.");
    ui.appendChat(linux, "mallory", NICK + ": highlighted message in another channel.");
    ui.appendChat(query, "alice", "Private message for the query view.");
    ui.markUnread(java);
    ui.markHighlight(linux);
    ui.markUnread(query);

    ui.selectTarget(channel);
    ui.setInputEnabled(true);
  }

  /** Every palette entry by name, so a colour the theme swallows shows up as a gap. */
  private static String mircPaletteLine() {
    String[] names = {
      "white", "black", "navy", "green", "red", "maroon", "purple", "orange", "yellow", "lime",
      "teal", "cyan", "blue", "pink", "grey", "silver"
    };
    StringBuilder line = new StringBuilder("palette:");
    for (int code = 0; code < names.length; code++) {
      line.append(String.format(" \u0003%02d%s\u0003", code, names[code]));
    }
    return line.append(" \u000304\u0016reversed\u000F \u000308,02pair\u0003").toString();
  }

  private void captureMenus(String theme) throws Exception {
    if (!wants("menu")) return;
    JMenuBar bar = onEdtCall(frame::getJMenuBar);
    if (bar == null) return;
    int count = onEdtCall(bar::getMenuCount);
    for (int i = 0; i < count; i++) {
      int index = i;
      JMenu menu = onEdtCall(() -> bar.getMenu(index));
      if (menu == null) continue;
      String scene = "menu-" + slug(onEdtCall(menu::getText));
      try {
        SwingUtilities.invokeLater(menu::doClick);
        settle(250);
        JPopupMenu popup = onEdtCall(menu::getPopupMenu);
        boolean showing = onEdtCall(popup::isShowing);
        boolean inFrame =
            showing && onEdtCall(() -> SwingUtilities.getWindowAncestor(popup)) == frame;
        if (inFrame) {
          captureWindow(theme, scene, frame);
        } else if (showing) {
          capture(theme, scene, popup);
        } else {
          System.out.println("  (menu did not open: " + scene + ")");
        }
      } finally {
        onEdt(() -> MenuSelectionManager.defaultManager().clearSelectedPath());
        settle(120);
      }
    }
  }

  private void captureViews(String theme) throws Exception {
    if (!wants("view")) return;
    Map<String, TargetRef> views = new LinkedHashMap<>();
    views.put("status", new TargetRef(SERVER_ID, "status"));
    views.put("query", new TargetRef(SERVER_ID, "alice"));
    views.put("notifications", TargetRef.notifications(SERVER_ID));
    views.put("channel-list", TargetRef.channelList(SERVER_ID));
    views.put("ignores", TargetRef.ignores(SERVER_ID));
    views.put("dcc-transfers", TargetRef.dccTransfers(SERVER_ID));
    views.put("monitor", TargetRef.monitorGroup(SERVER_ID));
    views.put("interceptors", TargetRef.interceptorsGroup(SERVER_ID));
    views.put("log-viewer", TargetRef.logViewer(SERVER_ID));
    views.put("app-unhandled-errors", TargetRef.applicationUnhandledErrors());
    views.put("app-inbound-dedup", TargetRef.applicationInboundDedup());
    views.put("app-plugins", TargetRef.applicationPlugins());
    views.put("app-jfr", TargetRef.applicationJfr());
    views.put("app-spring", TargetRef.applicationSpring());
    views.put("app-terminal", TargetRef.applicationTerminal());
    views.put("app-jhiccup", TargetRef.applicationJhiccup());
    for (Map.Entry<String, TargetRef> view : views.entrySet()) {
      String scene = "view-" + view.getKey();
      try {
        selectTarget(view.getValue());
        captureWindow(theme, scene, frame);
      } catch (Exception failure) {
        System.out.println("  (skipped " + scene + ": " + failure + ")");
      }
    }
  }

  private void selectTarget(TargetRef target) throws Exception {
    onEdt(
        () -> {
          ui.ensureTargetExists(target);
          ui.selectTarget(target);
        });
    settle(250);
  }

  /**
   * Opens a (possibly modal) window from the EDT, captures it (once per tab when {@code perTab}),
   * then closes it.
   */
  private void dialogScene(String theme, String scene, boolean perTab, Runnable opener)
      throws Exception {
    if (!wants(scene)) return;
    Set<Window> before = onEdtCall(ThemeGalleryCaptureClient::showingWindows);
    AtomicReference<Throwable> openFailure = new AtomicReference<>();
    // Modal dialogs block their opener, so never wait on this task.
    SwingUtilities.invokeLater(
        () -> {
          try {
            opener.run();
          } catch (Throwable failure) {
            openFailure.set(failure);
          }
        });
    try {
      Window opened = awaitNewWindow(before, openFailure);
      if (opened == null) {
        System.out.println("  (no window for " + scene + ": " + openFailure.get() + ")");
        return;
      }
      settle(350);
      Container root = onEdtCall(() -> contentRoot(opened));
      if (perTab) {
        crawlTabs(theme, scene, root, root);
      } else {
        capture(theme, scene, root);
      }
    } finally {
      onEdt(
          () -> {
            List<Window> extras = new ArrayList<>(showingWindows());
            extras.removeAll(before);
            for (Window extra : extras.reversed()) {
              extra.dispose();
            }
          });
      settle(300);
    }
  }

  /**
   * Captures {@code root} once per leaf tab reachable under {@code scope}, selecting each tab in
   * turn. A scope without tabs yields a single capture.
   */
  private void crawlTabs(String theme, String scene, Container root, Container scope)
      throws Exception {
    JTabbedPane tabs = onEdtCall(() -> firstShowing(scope, JTabbedPane.class));
    if (tabs == null) {
      capture(theme, scene, root);
      captureScrollOverflow(theme, scene, scope);
      return;
    }
    int count = onEdtCall(tabs::getTabCount);
    int original = onEdtCall(tabs::getSelectedIndex);
    for (int i = 0; i < count; i++) {
      int index = i;
      if (!onEdtCall(() -> tabs.isEnabledAt(index))) continue;
      String title = onEdtCall(() -> tabs.getTitleAt(index));
      onEdt(() -> tabs.setSelectedIndex(index));
      settle(200);
      Component page = onEdtCall(() -> tabs.getComponentAt(index));
      String child = scene + "--" + slug(title == null || title.isBlank() ? "tab" + index : title);
      if (page instanceof Container container) {
        crawlTabs(theme, child, root, container);
      } else {
        capture(theme, child, root);
      }
    }
    if (original >= 0) {
      onEdt(() -> tabs.setSelectedIndex(original));
    }
  }

  /** Pages taller than their viewport get a second, full-height capture of the scrolled view. */
  private void captureScrollOverflow(String theme, String scene, Container scope) throws Exception {
    Component view =
        onEdtCall(
            () -> {
              Component tallest = null;
              int overflow = SCROLL_OVERFLOW_SLACK_PX;
              for (JScrollPane pane : allShowing(scope, JScrollPane.class)) {
                Component candidate = pane.getViewport().getView();
                if (candidate == null) continue;
                int extra = candidate.getHeight() - pane.getViewport().getHeight();
                if (extra > overflow) {
                  overflow = extra;
                  tallest = candidate;
                }
              }
              return tallest;
            });
    if (view != null) {
      capture(theme, scene + "__full", view);
    }
  }

  private void captureWindow(String theme, String scene, Window window) throws Exception {
    capture(theme, scene, onEdtCall(() -> contentRoot(window)));
  }

  private void capture(String theme, String scene, Component component) throws Exception {
    if (!wants(scene)) return;
    BufferedImage image = onEdtCall(() -> render(component));
    // Encode off the EDT.
    Path file = outputDir.resolve(theme).resolve(scene + ".png");
    SwingComponentSnapshotSupport.writePng(file, image);
    manifest.computeIfAbsent(theme, key -> new ArrayList<>()).add(scene);
    System.out.println("  " + outputDir.relativize(file));
  }

  private static BufferedImage render(Component component) {
    int width = component.getWidth();
    int height = component.getHeight();
    if (width <= 0 || height <= 0) {
      throw new IllegalStateException("Nothing to draw for " + component.getClass().getName());
    }
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    Graphics2D graphics = image.createGraphics();
    try {
      Color background = component.getBackground();
      graphics.setColor(background != null ? background : Color.WHITE);
      graphics.fillRect(0, 0, width, height);
      // Not printAll: Swing hides table selection (and carets) while printing.
      component.paint(graphics);
    } finally {
      graphics.dispose();
    }
    return image;
  }

  private void showGalleryDialog(String title, JPanel content) {
    JDialog dialog = new JDialog(frame, "Theme gallery: " + title, false);
    dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
    dialog.setContentPane(content);
    dialog.pack();
    dialog.setLocationRelativeTo(frame);
    dialog.setVisible(true);
  }

  private void writeAuditSummary() throws IOException {
    if (auditFindings.isEmpty()) return;
    StringBuilder out = new StringBuilder();
    auditFindings.forEach(
        (theme, findings) -> {
          out.append("# ")
              .append(theme)
              .append(": ")
              .append(findings.size())
              .append(" finding(s)\n");
          for (String finding : findings) out.append(finding).append('\n');
          out.append('\n');
        });
    Files.writeString(outputDir.resolve("audit-summary.txt"), out.toString());
  }

  private void writeIndex() throws IOException {
    StringBuilder html = new StringBuilder();
    html.append("<!DOCTYPE html>\n<html lang=\"en\"><head><meta charset=\"utf-8\">\n")
        .append("<title>IRCafe theme gallery</title>\n<style>\n")
        .append("body{font-family:sans-serif;background:#16181c;color:#dde1e7;margin:24px}\n")
        .append("h2{margin-top:40px;border-bottom:1px solid #3a4048;padding-bottom:6px}\n")
        .append("figure{display:inline-block;vertical-align:top;margin:0 16px 20px 0}\n")
        .append("figcaption{font-size:12px;margin-bottom:4px;color:#9aa3af}\n")
        .append("img{max-width:640px;height:auto;border:1px solid #3a4048}\n")
        .append("nav a{color:#8fb4e8;margin-right:14px}\n")
        .append("</style></head><body>\n<h1>IRCafe theme gallery</h1>\n<nav>");
    for (String theme : manifest.keySet()) {
      html.append("<a href=\"#").append(theme).append("\">").append(theme).append("</a>");
    }
    html.append("</nav>\n");
    manifest.forEach(
        (theme, scenes) -> {
          html.append("<h2 id=\"").append(theme).append("\">").append(theme).append("</h2>\n");
          for (String scene : scenes) {
            String src = theme + "/" + scene + ".png";
            html.append("<figure><figcaption>")
                .append(scene)
                .append("</figcaption><a href=\"")
                .append(src)
                .append("\"><img loading=\"lazy\" src=\"")
                .append(src)
                .append("\" alt=\"")
                .append(theme)
                .append(' ')
                .append(scene)
                .append("\"></a></figure>\n");
          }
        });
    html.append("</body></html>\n");
    Files.writeString(outputDir.resolve("index.html"), html.toString());
  }

  private boolean wants(String scene) {
    if (sceneFilters.isEmpty()) return true;
    for (String filter : sceneFilters) {
      // "preferences" must also admit its per-tab captures, and "menu" every "menu-*" scene.
      if (scene.startsWith(filter) || filter.startsWith(scene)) return true;
    }
    return false;
  }

  private <T> T bean(Class<T> type) {
    return context.getBean(type);
  }

  private static MainFrame awaitMainFrame() throws Exception {
    long deadline = System.nanoTime() + Duration.ofSeconds(120).toNanos();
    while (System.nanoTime() < deadline) {
      MainFrame found =
          onEdtCall(
              () -> {
                for (Frame candidate : Frame.getFrames()) {
                  if (candidate instanceof MainFrame main && candidate.isShowing()) return main;
                }
                return null;
              });
      if (found != null) return found;
      Thread.sleep(100);
    }
    throw new IllegalStateException("The IRCafe main window never appeared.");
  }

  private static Window awaitNewWindow(Set<Window> before, AtomicReference<Throwable> openFailure)
      throws Exception {
    long deadline = System.nanoTime() + WINDOW_TIMEOUT.toNanos();
    while (System.nanoTime() < deadline) {
      if (openFailure.get() != null) return null;
      Window found =
          onEdtCall(
              () -> {
                for (Window candidate : showingWindows()) {
                  if (!before.contains(candidate) && candidate instanceof RootPaneContainer) {
                    return candidate;
                  }
                }
                return null;
              });
      if (found != null) return found;
      Thread.sleep(50);
    }
    return null;
  }

  private static Set<Window> showingWindows() {
    Set<Window> showing = new LinkedHashSet<>();
    for (Window window : Window.getWindows()) {
      if (window.isShowing()) showing.add(window);
    }
    return showing;
  }

  private static Container contentRoot(Window window) {
    return window instanceof RootPaneContainer container ? container.getRootPane() : window;
  }

  private static <T extends Component> T firstShowing(Container scope, Class<T> type) {
    List<T> found = allShowing(scope, type);
    return found.isEmpty() ? null : found.getFirst();
  }

  /** Breadth-first, so the outermost match comes first. */
  private static <T extends Component> List<T> allShowing(Container scope, Class<T> type) {
    List<T> found = new ArrayList<>();
    Deque<Component> queue = new ArrayDeque<>();
    queue.add(scope);
    while (!queue.isEmpty()) {
      Component next = queue.poll();
      if (!next.isShowing()) continue;
      if (type.isInstance(next)) found.add(type.cast(next));
      if (next instanceof Container container) {
        queue.addAll(Arrays.asList(container.getComponents()));
      }
    }
    return found;
  }

  private static void onEdt(Runnable task) throws Exception {
    SwingUtilities.invokeAndWait(task);
  }

  private static <T> T onEdtCall(Callable<T> task) throws Exception {
    AtomicReference<T> result = new AtomicReference<>();
    AtomicReference<Exception> failure = new AtomicReference<>();
    SwingUtilities.invokeAndWait(
        () -> {
          try {
            result.set(task.call());
          } catch (Exception e) {
            failure.set(e);
          }
        });
    if (failure.get() != null) throw failure.get();
    return result.get();
  }

  /** Lets queued EDT work (layout, deferred theme sync, repaint) drain before a capture. */
  private static void settle(long millis) throws Exception {
    onEdt(() -> {});
    Thread.sleep(millis);
    onEdt(() -> {});
    onEdt(() -> {});
  }

  private static void startWatchdog(Duration budget, String message) {
    Thread watchdog =
        new Thread(
            () -> {
              try {
                Thread.sleep(budget.toMillis());
              } catch (InterruptedException interrupted) {
                return;
              }
              System.err.println(message);
              Runtime.getRuntime().halt(2);
            },
            "theme-gallery-watchdog");
    watchdog.setDaemon(true);
    watchdog.start();
  }

  private static String runtimeConfigYaml(String theme) {
    return """
        irc:
          client:
            version: "IRCafe Theme Gallery"
          servers:
            - id: %s
              host: 127.0.0.1
              port: 6667
              tls: false
              nick: %s
              login: gallery
              realName: Theme Gallery
              autoJoin:
                - "%s"
        ircafe:
          ui:
            theme: %s
        %s    autoConnectOnStart: false
            layout:
              preserveDockLayout: false
            tray:
              enabled: false
            updateNotifier:
              enabled: false
        """
        .formatted(SERVER_ID, NICK, CHANNEL, theme, accentLine());
  }

  /**
   * {@code -DthemeGallery.accent=none} captures every theme with its own accent, a hex value forces
   * that accent onto every theme; by default the accent stays automatic, as a new user sees it.
   */
  private static String accentLine() {
    String accent = System.getProperty("themeGallery.accent", "").trim();
    if (accent.isEmpty() || accent.equalsIgnoreCase("default")) return "";
    if (accent.equalsIgnoreCase("none")) return "    accentMode: theme\n";
    return "    accentMode: custom\n    accentColor: \"" + accent + "\"\n";
  }

  private static List<String> csv(String raw) {
    List<String> values = new ArrayList<>();
    for (String part : raw.split(",")) {
      String value = part.trim().toLowerCase(Locale.ROOT);
      if (!value.isEmpty()) values.add(value);
    }
    return values;
  }

  private static String slug(String text) {
    String slug =
        (text == null ? "" : text)
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("(^-+|-+$)", "");
    return slug.isEmpty() ? "untitled" : slug;
  }

  private static void deleteRecursively(Path root) throws IOException {
    if (!Files.exists(root)) return;
    try (Stream<Path> paths = Files.walk(root)) {
      for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
        Files.delete(path);
      }
    }
  }
}

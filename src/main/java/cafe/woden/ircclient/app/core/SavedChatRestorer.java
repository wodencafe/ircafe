package cafe.woden.ircclient.app.core;

import cafe.woden.ircclient.app.api.UiPort;
import cafe.woden.ircclient.config.api.ConnectionRuntimeConfigPort;
import cafe.woden.ircclient.config.api.ServerCatalogPort;
import cafe.woden.ircclient.config.properties.LogProperties;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.util.RxVirtualSchedulers;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.swing.SwingUtilities;

/**
 * Brings back the channels and private chats saved for a server.
 *
 * <p>Channels are shown as disconnected until they are joined. Quassel Core keeps its own channels,
 * so only private chats are restored there.
 */
final class SavedChatRestorer {
  private static final int CHUNK_SIZE = 48;

  private final UiPort ui;
  private final ServerCatalogPort serverCatalog;
  private final ConnectionRuntimeConfigPort runtimeConfig;
  private final LogProperties logProps;
  private final Predicate<String> isQuasselCoreServer;

  private final CompositeDisposable disposables = new CompositeDisposable();
  private final Map<String, Long> activeRunByServer = new HashMap<>();
  private long lastRunId;
  private final Map<String, Set<String>> joinedChannelKeysByServer = new ConcurrentHashMap<>();

  private record SavedChats(List<String> privateChats, List<String> channels) {}

  SavedChatRestorer(
      UiPort ui,
      ServerCatalogPort serverCatalog,
      ConnectionRuntimeConfigPort runtimeConfig,
      LogProperties logProps,
      Predicate<String> isQuasselCoreServer) {
    this.ui = Objects.requireNonNull(ui, "ui");
    this.serverCatalog = Objects.requireNonNull(serverCatalog, "serverCatalog");
    this.runtimeConfig = Objects.requireNonNull(runtimeConfig, "runtimeConfig");
    this.logProps = Objects.requireNonNull(logProps, "logProps");
    this.isQuasselCoreServer = Objects.requireNonNull(isQuasselCoreServer, "isQuasselCoreServer");
  }

  void shutdown() {
    disposables.dispose();
    activeRunByServer.clear();
  }

  void noteJoinedChannel(String serverId, String channel) {
    String sid = Objects.toString(serverId, "").trim();
    String key = channelKey(channel);
    if (sid.isEmpty() || key.isEmpty()) return;
    joinedChannelKeysByServer.computeIfAbsent(sid, __ -> ConcurrentHashMap.newKeySet()).add(key);
  }

  void forgetJoinedChannel(String serverId, String channel) {
    String sid = Objects.toString(serverId, "").trim();
    String key = channelKey(channel);
    if (sid.isEmpty() || key.isEmpty()) return;
    Set<String> keys = joinedChannelKeysByServer.get(sid);
    if (keys == null) return;
    keys.remove(key);
    if (keys.isEmpty()) {
      joinedChannelKeysByServer.remove(sid);
    }
  }

  /** Stops restoring this server's chats. */
  void cancel(String serverId) {
    activeRunByServer.remove(serverId);
  }

  void onDisconnected(String serverId) {
    cancel(serverId);
    joinedChannelKeysByServer.remove(serverId);
    // A removed server disconnects after it has left the server list.
    if (serverCatalog.containsId(serverId)) showSavedChannels(serverId);
  }

  /** Shows the saved channels right away, as disconnected. */
  void showSavedChannels(String serverId) {
    if (isQuasselCoreServer.test(serverId)) return;
    List<String> channels = runtimeConfig.readKnownChannels(serverId);
    if (channels == null) return;
    for (String channel : channels) {
      showDisconnectedChannel(serverId, channel);
    }
  }

  /** Reads the saved chats in the background, then adds them a few at a time. */
  void restoreAfterConnecting(String serverId) {
    long runId = ++lastRunId;
    activeRunByServer.put(serverId, runId);
    disposables.add(
        Single.fromCallable(() -> readSavedChats(serverId))
            .subscribeOn(RxVirtualSchedulers.io())
            .observeOn(AppSchedulers.edt())
            .subscribe(
                saved -> restore(serverId, runId, saved),
                err -> {
                  // Best effort: failure here should not disrupt live connection handling.
                }));
  }

  private SavedChats readSavedChats(String serverId) {
    List<String> privateChats = List.of();
    if (Boolean.TRUE.equals(logProps.savePrivateMessageList())) {
      try {
        privateChats =
            uniqueNames(runtimeConfig.readPrivateMessageTargets(serverId)).stream()
                // Older versions could save "title" as a private chat by mistake.
                .filter(nick -> !"title".equalsIgnoreCase(nick))
                .toList();
      } catch (Exception ignored) {
        // Still restore the channels.
      }
    }

    List<String> channels = List.of();
    if (!isQuasselCoreServer.test(serverId)) {
      try {
        channels = uniqueNames(runtimeConfig.readKnownChannels(serverId));
      } catch (Exception ignored) {
        // Still restore the private chats.
      }
    }
    return new SavedChats(privateChats, channels);
  }

  private void restore(String serverId, long runId, SavedChats saved) {
    if (!isActive(serverId, runId) || !serverCatalog.containsId(serverId)) return;
    restoreInChunks(
        serverId, runId, saved.privateChats(), 0, nick -> showPrivateChat(serverId, nick));
    restoreInChunks(
        serverId,
        runId,
        saved.channels(),
        0,
        channel -> {
          if (isJoined(serverId, channel) || isQuasselCoreServer.test(serverId)) return;
          showDisconnectedChannel(serverId, channel);
        });
  }

  private void restoreInChunks(
      String serverId, long runId, List<String> names, int start, Consumer<String> show) {
    if (!isActive(serverId, runId)) return;
    int end = Math.min(start + CHUNK_SIZE, names.size());
    names.subList(start, end).forEach(show);
    if (end < names.size() && isActive(serverId, runId)) {
      SwingUtilities.invokeLater(() -> restoreInChunks(serverId, runId, names, end, show));
    }
  }

  private boolean isActive(String serverId, long runId) {
    return Objects.equals(activeRunByServer.get(serverId), runId);
  }

  private void showPrivateChat(String serverId, String nick) {
    try {
      ui.ensureTargetExists(new TargetRef(serverId, nick));
    } catch (Exception ignored) {
      // Still restore the other chats.
    }
  }

  private void showDisconnectedChannel(String serverId, String channel) {
    String name = Objects.toString(channel, "").trim();
    if (name.isEmpty()) return;
    try {
      TargetRef target = new TargetRef(serverId, name);
      if (!target.isChannel()) return;
      ui.ensureTargetExists(target);
      ui.setChannelDisconnected(target, true);
    } catch (Exception ignored) {
      // Still restore the other channels.
    }
  }

  private boolean isJoined(String serverId, String channel) {
    Set<String> keys = joinedChannelKeysByServer.get(serverId);
    return keys != null && keys.contains(channelKey(channel));
  }

  private static List<String> uniqueNames(List<String> saved) {
    if (saved == null) return List.of();
    List<String> names = new ArrayList<>(saved.size());
    Set<String> seen = new HashSet<>();
    for (String value : saved) {
      String name = Objects.toString(value, "").trim();
      if (!name.isEmpty() && seen.add(name.toLowerCase(Locale.ROOT))) names.add(name);
    }
    return List.copyOf(names);
  }

  private static String channelKey(String channel) {
    return Objects.toString(channel, "").trim().toLowerCase(Locale.ROOT);
  }
}

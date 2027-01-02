package cafe.woden.ircclient.app.core;

import cafe.woden.ircclient.app.api.ConnectionState;
import cafe.woden.ircclient.app.api.UiPort;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Remembers how each server's connection is doing and shows changes to the user.
 *
 * <p>It only keeps and shows the status; {@link ConnectionCoordinator} decides what it is.
 */
final class ServerConnectionStatuses {
  private final UiPort ui;

  /** Per-server connection states (missing => {@link ConnectionState#DISCONNECTED}). */
  private final Map<String, ConnectionState> states = new HashMap<>();

  /** Per-server desired online intent (missing => false/offline). */
  private final Set<String> desiredOnline = new HashSet<>();

  /** Last connection-related error/reason shown in UI tooltips. */
  private final Map<String, String> lastErrorByServer = new HashMap<>();

  /** Next reconnect attempt wall-clock (epoch ms), when scheduled. */
  private final Map<String, Long> nextRetryAtByServer = new HashMap<>();

  ServerConnectionStatuses(UiPort ui) {
    this.ui = Objects.requireNonNull(ui, "ui");
  }

  int connectedCount() {
    return connectedServerIds().size();
  }

  Set<String> connectedServerIds() {
    Set<String> out = new HashSet<>();
    for (var e : states.entrySet()) {
      if (e.getValue() == ConnectionState.CONNECTED) {
        out.add(e.getKey());
      }
    }
    return Set.copyOf(out);
  }

  ConnectionState stateOf(String sid) {
    if (sid == null) return ConnectionState.DISCONNECTED;
    return states.getOrDefault(sid, ConnectionState.DISCONNECTED);
  }

  boolean isDesiredOnline(String sid) {
    if (sid == null) return false;
    return desiredOnline.contains(sid);
  }

  void setDesiredOnline(String sid, boolean desired) {
    if (sid == null) return;
    boolean old = desiredOnline.contains(sid);
    if (desired == old) return;
    if (desired) desiredOnline.add(sid);
    else desiredOnline.remove(sid);
    ui.setServerDesiredOnline(sid, desired);
  }

  void setState(String sid, ConnectionState state) {
    if (sid == null) return;
    ConnectionState st = state == null ? ConnectionState.DISCONNECTED : state;
    if (st == ConnectionState.DISCONNECTED) {
      states.remove(sid);
    } else {
      states.put(sid, st);
    }
    ui.setServerConnectionState(sid, st);
  }

  void setLastError(String sid, String error) {
    String id = Objects.toString(sid, "").trim();
    if (id.isEmpty()) return;
    String next = Objects.toString(error, "").trim();
    String prev = lastErrorByServer.getOrDefault(id, "");
    if (next.isEmpty()) {
      if (!prev.isEmpty()) {
        lastErrorByServer.remove(id);
        publishDetails(id);
      }
      return;
    }
    if (Objects.equals(prev, next)) return;
    lastErrorByServer.put(id, next);
    publishDetails(id);
  }

  void setNextRetryAtMs(String sid, Long atMs) {
    String id = Objects.toString(sid, "").trim();
    if (id.isEmpty()) return;
    Long normalized = (atMs == null || atMs <= 0L) ? null : atMs;
    Long prev = nextRetryAtByServer.get(id);
    if (Objects.equals(prev, normalized)) return;
    if (normalized == null) {
      nextRetryAtByServer.remove(id);
    } else {
      nextRetryAtByServer.put(id, normalized);
    }
    publishDetails(id);
  }

  void clearDetails(String sid) {
    String id = Objects.toString(sid, "").trim();
    if (id.isEmpty()) return;
    boolean changed = false;
    if (lastErrorByServer.remove(id) != null) changed = true;
    if (nextRetryAtByServer.remove(id) != null) changed = true;
    if (changed) {
      publishDetails(id);
    }
  }

  private void publishDetails(String sid) {
    String id = Objects.toString(sid, "").trim();
    if (id.isEmpty()) return;
    ui.setServerConnectionDiagnostics(
        id, lastErrorByServer.getOrDefault(id, ""), nextRetryAtByServer.get(id));
  }

  /** Shows how all the servers are doing together, and which buttons can do something. */
  void showSummary(List<String> ids, int setupPending) {
    int total = ids.size();

    if (total == 0) {
      ui.setConnectionControlsEnabled(false, false);
      ui.setConnectionStatusText("No servers configured");
      return;
    }

    int connected = 0;
    int connecting = 0;
    int reconnecting = 0;
    int disconnecting = 0;
    int desired = 0;

    for (String sid : ids) {
      if (isDesiredOnline(sid)) desired++;
      ConnectionState st = stateOf(sid);
      switch (st) {
        case CONNECTED -> connected++;
        case CONNECTING -> connecting++;
        case RECONNECTING -> reconnecting++;
        case DISCONNECTING -> disconnecting++;
        case DISCONNECTED -> {}
      }
    }

    boolean connectEnabled = desired < total;
    boolean disconnectEnabled = desired > 0;

    ui.setConnectionControlsEnabled(connectEnabled, disconnectEnabled);

    String text;
    if (disconnecting > 0) {
      text =
          total <= 1 ? "Disconnecting…" : ("Disconnecting (" + disconnecting + "/" + total + ")…");
    } else if (connecting > 0 && connected == 0 && reconnecting == 0) {
      text = total <= 1 ? "Connecting…" : ("Connecting (" + connecting + "/" + total + ")…");
    } else if (reconnecting > 0 && connected == 0 && connecting == 0) {
      text = total <= 1 ? "Reconnecting…" : ("Reconnecting (" + reconnecting + "/" + total + ")…");
    } else if (connected > 0) {
      text = total <= 1 ? "Connected" : ("Connected (" + connected + "/" + total + ")");
      if (connecting > 0) text += ", connecting…";
      if (reconnecting > 0) text += ", reconnecting…";
    } else {
      text = "Disconnected";
    }
    if (setupPending > 0) {
      text +=
          setupPending == 1
              ? " (Quassel setup required)"
              : (" (Quassel setup required: " + setupPending + ")");
    }

    ui.setConnectionStatusText(text);
  }
}

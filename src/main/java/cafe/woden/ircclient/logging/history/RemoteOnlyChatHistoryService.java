package cafe.woden.ircclient.logging.history;

import static cafe.woden.ircclient.util.Ircv3CapabilityNames.CHATHISTORY;

import cafe.woden.ircclient.app.api.ChatHistoryFeaturePort;
import cafe.woden.ircclient.config.execution.ExecutorConfig;
import cafe.woden.ircclient.config.properties.ConfigPropertyKeys;
import cafe.woden.ircclient.irc.ChatHistoryEntry;
import cafe.woden.ircclient.irc.playback.IrcBouncerPlaybackPort;
import cafe.woden.ircclient.irc.port.IrcChatHistoryPort;
import cafe.woden.ircclient.irc.port.IrcCurrentNickPort;
import cafe.woden.ircclient.logging.LogLine;
import cafe.woden.ircclient.model.LogDirection;
import cafe.woden.ircclient.model.LogKind;
import cafe.woden.ircclient.model.TargetRef;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Single;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.StyledDocument;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.jmolecules.architecture.layered.InfrastructureLayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Remote-only chat history paging (IRCv3 CHATHISTORY), used when DB logging is disabled. */
@Component
@ConditionalOnProperty(
    prefix = ConfigPropertyKeys.IRCAFE_LOGGING_PREFIX,
    name = ConfigPropertyKeys.ENABLED_PROPERTY,
    havingValue = ConfigPropertyKeys.FALSE_VALUE,
    matchIfMissing = true)
@InfrastructureLayer
@RequiredArgsConstructor
public class RemoteOnlyChatHistoryService implements ChatHistoryService {

  private static final Logger log = LoggerFactory.getLogger(RemoteOnlyChatHistoryService.class);

  private static final int DEFAULT_PAGE_SIZE = 75;

  @NonNull private final IrcChatHistoryPort irc;
  @NonNull private final IrcCurrentNickPort currentNickPort;

  @NonNull
  @Qualifier("ircClientService")
  private final IrcBouncerPlaybackPort bouncerPlayback;

  @NonNull private final ChatHistoryBatchBus batchBus;
  private final ZncPlaybackBus zncPlaybackBus;
  @NonNull private final ChatHistoryTranscriptPort transcripts;
  @NonNull private final ChatHistoryFeaturePort chatHistoryFeatureSupport;

  @NonNull
  @Qualifier(ExecutorConfig.REMOTE_CHAT_HISTORY_EXECUTOR)
  private final ExecutorService exec;

  @NonNull private final OlderHistoryPager olderHistoryPager;

  private final ConcurrentHashMap<TargetRef, LogCursor> oldestCursor = new ConcurrentHashMap<>();
  private final ConcurrentHashMap<TargetRef, Boolean> noMoreOlder = new ConcurrentHashMap<>();
  private final ConcurrentHashMap<TargetRef, Boolean> inFlight = new ConcurrentHashMap<>();
  private final ConcurrentHashMap<TargetRef, Boolean> handlerInstalled = new ConcurrentHashMap<>();
  private final ConcurrentHashMap<TargetRef, DocumentListener> docListeners =
      new ConcurrentHashMap<>();

  @Override
  public void onTargetSelected(TargetRef target) {
    if (!shouldOfferPaging(target)) return;

    SwingUtilities.invokeLater(
        () -> {
          StyledDocument doc = transcripts.document(target);
          if (doc == null) return;

          if (doc.getLength() > 0) {
            ensureLoadOlderControlAndHandler(target);
            return;
          }

          // Don’t show “Load older” on an empty transcript. Arm it for when local messages arrive.
          docListeners.computeIfAbsent(
              target,
              t -> {
                DocumentListener l =
                    new DocumentListener() {
                      @Override
                      public void insertUpdate(DocumentEvent e) {
                        arm();
                      }

                      @Override
                      public void removeUpdate(DocumentEvent e) {
                        // ignore
                      }

                      @Override
                      public void changedUpdate(DocumentEvent e) {
                        // ignore
                      }

                      private void arm() {
                        SwingUtilities.invokeLater(
                            () -> {
                              StyledDocument d = transcripts.document(target);
                              if (d == null || d.getLength() == 0) return;

                              ensureLoadOlderControlAndHandler(target);

                              DocumentListener existing = docListeners.remove(target);
                              if (existing != null) {
                                try {
                                  d.removeDocumentListener(existing);
                                } catch (Exception ignored) {
                                }
                              }
                            });
                      }
                    };
                try {
                  doc.addDocumentListener(l);
                } catch (Exception ignored) {
                }
                return l;
              });
        });
  }

  @Override
  public boolean isEnabled() {
    return true;
  }

  @Override
  public void reset(TargetRef target) {
    if (target == null) return;
    oldestCursor.remove(target);
    noMoreOlder.remove(target);
    inFlight.remove(target);
    handlerInstalled.remove(target);

    DocumentListener l = docListeners.remove(target);
    if (l != null) {
      try {
        StyledDocument doc = transcripts.document(target);
        if (doc != null) doc.removeDocumentListener(l);
      } catch (Exception ignored) {
      }
    }

    try {
      transcripts.setLoadOlderMessagesControlState(target, LoadOlderControlState.READY);
    } catch (Exception ignored) {
    }
  }

  @Override
  public boolean canReloadRecent(TargetRef target) {
    if (target == null) return false;
    if (!shouldOfferPaging(target)) return false;
    // Allow reload even when transcript is empty.
    return chatHistoryFeatureSupport.isRemoteHistoryAvailable(target.serverId());
  }

  @Override
  public void reloadRecent(TargetRef target) {
    if (!canReloadRecent(target)) return;

    // Seed cursor to "now" so remote history BEFORE now yields the most recent messages.
    LogCursor seed = new LogCursor(System.currentTimeMillis(), 0);
    oldestCursor.put(target, seed);
    noMoreOlder.remove(target);

    int limit = 100;
    try {
      limit = transcripts.chatHistoryInitialLoadLines();
    } catch (Exception ignored) {
      limit = 100;
    }
    if (limit <= 0) return;
    final int limitFinal = Math.max(1, limit);

    if (Boolean.TRUE.equals(inFlight.putIfAbsent(target, Boolean.TRUE))) return;

    exec.execute(
        () -> {
          try {
            LoadOlderResult res = fetchRemote(target, limitFinal);
            if (res != null) {
              try {
                oldestCursor.put(target, res.newOldestCursor());
                if (!res.hasMore()) noMoreOlder.put(target, Boolean.TRUE);
              } catch (Exception ignored) {
              }
            }

            SwingUtilities.invokeLater(
                () -> {
                  try {
                    if (res == null) return;
                    List<LogLine> lines = res.linesOldestFirst();
                    if (lines == null || lines.isEmpty()) return;

                    // Explicit batch boundary so filtered placeholders/hints don't "bridge" across
                    // separate loads.
                    transcripts.beginHistoryInsertBatch(target);

                    // Now that we have something to show, enable the paging control (if available).
                    try {
                      ensureLoadOlderControlAndHandler(target);
                    } catch (Exception ignored) {
                    }

                    int insertAt = 0;
                    try {
                      insertAt = transcripts.loadOlderInsertOffset(target);
                    } catch (Exception ignored) {
                      insertAt = 0;
                    }
                    int pos = insertAt;
                    int inserted = 0;
                    for (LogLine line : lines) {
                      pos = HistoryLineInserter.insertAt(transcripts, target, pos, line);
                      inserted++;
                    }

                    if (inserted > 0) {
                      try {
                        transcripts.ensureHistoryDivider(target, pos, "Earlier messages");
                      } catch (Exception ignored) {
                      }
                    }

                    try {
                      transcripts.setLoadOlderMessagesControlState(
                          target,
                          res.hasMore()
                              ? LoadOlderControlState.READY
                              : LoadOlderControlState.EXHAUSTED);
                    } catch (Exception ignored) {
                    }
                  } finally {
                    try {
                      transcripts.endHistoryInsertBatch(target);
                    } catch (Exception ignored) {
                    }
                  }
                });
          } finally {
            inFlight.remove(target);
          }
        });
  }

  @Override
  public boolean canLoadOlder(TargetRef target) {
    if (!shouldOfferPaging(target)) return false;
    if (!chatHistoryFeatureSupport.isRemoteHistoryAvailable(target.serverId())) return false;
    if (Boolean.TRUE.equals(noMoreOlder.get(target))) return false;
    if (Boolean.TRUE.equals(inFlight.get(target))) return false;

    // Don’t advertise paging if the transcript is still empty.
    try {
      StyledDocument doc = transcripts.document(target);
      if (doc == null || doc.getLength() == 0) return false;
    } catch (Exception ignored) {
    }
    return true;
  }

  @Override
  public Single<LoadOlderResult> loadOlder(TargetRef target, int limit) {
    return Single.defer(() -> startLoadOlder(target, limit));
  }

  private Single<LoadOlderResult> startLoadOlder(TargetRef target, int limit) {
    if (target == null) {
      return Single.just(emptyPage(new LogCursor(0, 0), false));
    }
    if (!shouldOfferPaging(target)) {
      return Single.just(emptyPage(currentCursorOrOrigin(target), false));
    }

    final int pageSize = Math.max(1, limit);
    if (Boolean.TRUE.equals(inFlight.putIfAbsent(target, Boolean.TRUE))) {
      return Single.just(emptyPage(currentCursorOrOrigin(target), true));
    }

    return Single.create(
        emitter -> {
          try {
            exec.execute(() -> emitter.onSuccess(fetchOlderPageSafely(target, pageSize)));
          } catch (RuntimeException e) {
            // The executor refused the task, so no worker will ever release the guard.
            inFlight.remove(target);
            emitter.onError(e);
          }
        });
  }

  /** Fetches one page and releases the in-flight guard before the result is handed on. */
  private LoadOlderResult fetchOlderPageSafely(TargetRef target, int pageSize) {
    try {
      LoadOlderResult res = fetchRemote(target, pageSize);
      oldestCursor.put(target, res.newOldestCursor());
      if (!res.hasMore()) noMoreOlder.put(target, Boolean.TRUE);
      return res;
    } catch (Exception e) {
      log.warn("Remote older-history fetch failed for {}", target, e);
      return emptyPage(currentCursorOrOrigin(target), true);
    } finally {
      inFlight.remove(target);
    }
  }

  private LogCursor currentCursorOrOrigin(TargetRef target) {
    return oldestCursor.getOrDefault(target, new LogCursor(0, 0));
  }

  private static LoadOlderResult emptyPage(LogCursor cursor, boolean hasMore) {
    return new LoadOlderResult(List.of(), cursor, hasMore);
  }

  private void ensureLoadOlderControlAndHandler(TargetRef target) {
    final java.awt.Component control = transcripts.ensureLoadOlderMessagesControl(target);

    if (Boolean.TRUE.equals(noMoreOlder.getOrDefault(target, false))) {
      transcripts.setLoadOlderMessagesControlState(target, LoadOlderControlState.EXHAUSTED);
      return;
    }

    if (!chatHistoryFeatureSupport.isRemoteHistoryAvailable(target.serverId())) {
      transcripts.setLoadOlderMessagesControlState(target, LoadOlderControlState.UNAVAILABLE);
      return;
    }

    transcripts.setLoadOlderMessagesControlState(target, LoadOlderControlState.READY);
    oldestCursor.computeIfAbsent(target, t -> new LogCursor(seedCursorEpochMs(t), 0));

    if (Boolean.TRUE.equals(handlerInstalled.putIfAbsent(target, Boolean.TRUE))) {
      return;
    }

    transcripts.setLoadOlderMessagesControlHandler(
        target,
        olderHistoryPager.handler(this, target, control, DEFAULT_PAGE_SIZE, "Earlier messages"));
  }

  private long seedCursorEpochMs(TargetRef target) {
    try {
      OptionalLong earliest = transcripts.earliestTimestampEpochMs(target);
      if (earliest.isPresent() && earliest.getAsLong() > 0) return earliest.getAsLong();
    } catch (Exception ignored) {
    }
    return System.currentTimeMillis();
  }

  private LoadOlderResult fetchRemote(TargetRef target, int limit) {
    String sid = Objects.toString(target.serverId(), "");
    String tgt = Objects.toString(target.target(), "");
    if (sid.isBlank() || tgt.isBlank()) {
      return new LoadOlderResult(List.of(), new LogCursor(0, 0), false);
    }

    LogCursor cur =
        oldestCursor.computeIfAbsent(target, t -> new LogCursor(seedCursorEpochMs(t), 0));
    OptionalLong earliestLocal = transcripts.earliestTimestampEpochMs(target);
    if (cur.id() == 0
        && earliestLocal.isPresent()
        && earliestLocal.getAsLong() > 0
        && earliestLocal.getAsLong() < cur.tsEpochMs()) {
      cur = new LogCursor(earliestLocal.getAsLong(), 0);
      oldestCursor.put(target, cur);
    }
    long beforeExclusive = Math.max(0L, cur.tsEpochMs());

    Optional<String> myNickOpt = Optional.empty();
    try {
      myNickOpt = currentNickPort.currentNick(sid);
    } catch (Exception ignored) {
      myNickOpt = Optional.empty();
    }
    final String myNick = myNickOpt.orElse("");

    boolean useChatHistory = chatHistoryFeatureSupport.isAvailable(sid);
    boolean useZnc = !useChatHistory && chatHistoryFeatureSupport.isZncPlaybackAvailable(sid);
    Duration remoteTimeout = ChatHistorySettings.remoteRequestTimeout(transcripts);
    Duration remoteZncPlaybackTimeout = ChatHistorySettings.remoteZncPlaybackTimeout(transcripts);
    Duration remoteZncPlaybackWindow = ChatHistorySettings.remoteZncPlaybackWindow(transcripts);

    if (useChatHistory) {
      var wait = batchBus.awaitNext(sid, tgt, remoteTimeout);
      try {
        Completable send = irc.requestChatHistoryBefore(sid, tgt, beforeExclusive, limit);
        if (send != null) {
          try {
            boolean completed = send.blockingAwait(remoteTimeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!completed) {
              log.debug(
                  "remote CHATHISTORY request timed out for {} / {} while awaiting completion",
                  sid,
                  tgt);
            }
          } catch (Exception ignored) {
          }
        }
      } catch (Exception e) {
        log.debug("remote CHATHISTORY request failed for {} / {}", sid, tgt, e);
      }

      ChatHistoryBatchBus.BatchEvent ev;
      try {
        ev = wait.get(remoteTimeout.toMillis(), TimeUnit.MILLISECONDS);
      } catch (TimeoutException te) {
        return new LoadOlderResult(List.of(), cur, true);
      } catch (Exception e) {
        return new LoadOlderResult(List.of(), cur, true);
      }

      List<ChatHistoryEntry> entries = ev == null ? List.of() : ev.entries();
      if (entries == null || entries.isEmpty()) {
        return new LoadOlderResult(List.of(), cur, false);
      }

      ArrayList<LogLine> lines = new ArrayList<>(entries.size());
      for (ChatHistoryEntry entry : entries) {
        if (entry == null) continue;
        long ts = entry.at() != null ? entry.at().toEpochMilli() : System.currentTimeMillis();
        String from = safe(entry.from());
        String txt = safe(entry.text());
        boolean outgoing = !myNick.isBlank() && from.equalsIgnoreCase(myNick);

        LogKind kind =
            switch (entry.kind()) {
              case ACTION -> LogKind.ACTION;
              case NOTICE -> LogKind.NOTICE;
              case PRIVMSG -> LogKind.CHAT;
            };
        LogDirection dir = outgoing ? LogDirection.OUT : LogDirection.IN;

        lines.add(
            new LogLine(
                sid,
                tgt,
                ts,
                dir,
                kind,
                from,
                txt,
                outgoing,
                false,
                metaJson(CHATHISTORY, ev.batchId())));
      }

      lines.sort(
          Comparator.comparingLong(LogLine::tsEpochMs)
              .thenComparing(LogLine::target)
              .thenComparing(l -> safe(l.fromNick()))
              .thenComparing(LogLine::text));

      long earliest = lines.get(0).tsEpochMs();
      long nextBefore = earliest > 0 ? Math.max(0, earliest - 1) : 0;

      boolean hasMore = lines.size() >= limit;
      return new LoadOlderResult(lines, new LogCursor(nextBefore, 0), hasMore);
    }

    if (useZnc) {
      if (zncPlaybackBus == null) {
        return new LoadOlderResult(List.of(), cur, true);
      }

      // ZNC playback is time-window based; request a backward window ending at beforeExclusive.
      Duration window = remoteZncPlaybackWindow;
      Instant end = Instant.ofEpochMilli(beforeExclusive);
      Instant start = end.minus(window);

      var wait = zncPlaybackBus.awaitNext(sid, tgt, remoteZncPlaybackTimeout);
      try {
        Completable send = bouncerPlayback.requestZncPlaybackRange(sid, tgt, start, end);
        if (send != null) {
          try {
            boolean completed =
                send.blockingAwait(remoteZncPlaybackTimeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!completed) {
              log.debug(
                  "remote ZNC playback request timed out for {} / {} while awaiting completion",
                  sid,
                  tgt);
            }
          } catch (Exception ignored) {
          }
        }
      } catch (IllegalStateException busy) {
        // Another playback capture is in flight; allow retry.
        return new LoadOlderResult(List.of(), cur, true);
      } catch (Exception e) {
        log.debug("remote ZNC playback request failed for {} / {}", sid, tgt, e);
      }

      ZncPlaybackBus.PlaybackEvent pev;
      try {
        pev = wait.get(remoteZncPlaybackTimeout.toMillis(), TimeUnit.MILLISECONDS);
      } catch (TimeoutException te) {
        return new LoadOlderResult(List.of(), cur, true);
      } catch (Exception e) {
        return new LoadOlderResult(List.of(), cur, true);
      }

      List<ChatHistoryEntry> entries = (pev == null) ? List.of() : pev.entries();
      if (entries == null) entries = List.of();

      if (entries.isEmpty()) {
        // No lines in this window: advance cursor earlier to avoid repeating the same range.
        long nextBefore = Math.max(0L, beforeExclusive - window.toMillis());
        boolean hasMore = nextBefore > 0;
        return new LoadOlderResult(List.of(), new LogCursor(nextBefore, 0), hasMore);
      }

      ArrayList<LogLine> lines = new ArrayList<>(entries.size());
      for (ChatHistoryEntry entry : entries) {
        if (entry == null) continue;
        long ts = entry.at() != null ? entry.at().toEpochMilli() : System.currentTimeMillis();
        String from = safe(entry.from());
        String txt = safe(entry.text());
        boolean outgoing = !myNick.isBlank() && from.equalsIgnoreCase(myNick);

        LogKind kind =
            switch (entry.kind()) {
              case ACTION -> LogKind.ACTION;
              case NOTICE -> LogKind.NOTICE;
              case PRIVMSG -> LogKind.CHAT;
            };
        LogDirection dir = outgoing ? LogDirection.OUT : LogDirection.IN;

        lines.add(
            new LogLine(
                sid,
                tgt,
                ts,
                dir,
                kind,
                from,
                txt,
                outgoing,
                false,
                metaJson("znc-playback", null)));
      }

      lines.sort(
          Comparator.comparingLong(LogLine::tsEpochMs)
              .thenComparing(LogLine::target)
              .thenComparing(l -> safe(l.fromNick()))
              .thenComparing(LogLine::text));

      long earliest = lines.get(0).tsEpochMs();
      long nextBefore =
          earliest > 0
              ? Math.max(0, earliest - 1)
              : Math.max(0L, beforeExclusive - window.toMillis());

      // We don't know if more exists; if we got any lines, allow more.
      return new LoadOlderResult(lines, new LogCursor(nextBefore, 0), nextBefore > 0);
    }

    // Neither CHATHISTORY nor ZNC playback is available.
    return new LoadOlderResult(List.of(), cur, false);
  }

  private boolean shouldOfferPaging(TargetRef target) {
    if (target == null) return false;
    if (target.isUiOnly()) return false;
    String t = Objects.toString(target.target(), "");
    if (t.isBlank()) return false;
    return !"status".equalsIgnoreCase(t);
  }

  private static String safe(String s) {
    return s == null ? "" : s;
  }

  private static String escapeJson(String s) {
    if (s == null || s.isEmpty()) return "";
    StringBuilder sb = new StringBuilder(s.length() + 16);
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      switch (c) {
        case '"' -> sb.append("\\\"");
        case '\\' -> sb.append("\\\\");
        case '\n' -> sb.append("\\n");
        case '\r' -> sb.append("\\r");
        case '\t' -> sb.append("\\t");
        default -> {
          if (c < 0x20) sb.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
          else sb.append(c);
        }
      }
    }
    return sb.toString();
  }

  private static String metaJson(String source, String batchId) {
    String src = escapeJson(source);
    String bid = escapeJson(batchId);
    if (bid == null || bid.isBlank()) return "{\"source\":\"" + src + "\"}";
    return "{\"source\":\"" + src + "\",\"batch\":\"" + bid + "\"}";
  }
}

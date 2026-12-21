package cafe.woden.ircclient.logging.history;

import cafe.woden.ircclient.app.api.ChatHistoryFeaturePort;
import cafe.woden.ircclient.config.properties.LogProperties;
import cafe.woden.ircclient.irc.playback.IrcBouncerPlaybackPort;
import cafe.woden.ircclient.irc.port.IrcChatHistoryPort;
import cafe.woden.ircclient.logging.ChatLogRepository;
import cafe.woden.ircclient.logging.LogLine;
import cafe.woden.ircclient.logging.LogRow;
import cafe.woden.ircclient.model.LogDirection;
import cafe.woden.ircclient.model.LogKind;
import cafe.woden.ircclient.model.TargetRef;
import io.reactivex.rxjava3.core.Single;
import java.awt.Component;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import javax.swing.SwingUtilities;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Loads recent log lines from the database and replays them into the transcript when a target is
 * selected.
 */
@RequiredArgsConstructor
public final class DbChatHistoryService implements ChatHistoryService {

  private static final Logger log = LoggerFactory.getLogger(DbChatHistoryService.class);

  private static final int DEFAULT_PAGE_SIZE = 200;
  private static final int MIN_LOAD_OLDER_LINES_PER_CHUNK = 2;
  private static final int INITIAL_PREFILL_FAST_PATH_MAX_LINES = 100;

  private static final DateTimeFormatter HISTORY_DIVIDER_DATE_FMT =
      DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM);

  private final ChatLogRepository repo;
  private final LogProperties props;
  private final ChatHistoryTranscriptPort transcripts;

  // Optional remote fill when DB runs out:
  //  - Prefer IRCv3 CHATHISTORY (soju / servers that support it)
  //  - Fall back to ZNC playback (znc.in/playback) when available
  @NonNull private final IrcChatHistoryPort irc;
  @NonNull private final IrcBouncerPlaybackPort bouncerPlayback;
  @NonNull private final ChatHistoryIngestBus ingestBus;
  @NonNull private final ChatHistoryFeaturePort chatHistoryFeatureSupport;

  private final ConcurrentHashMap<TargetRef, LogCursor> oldestCursor = new ConcurrentHashMap<>();

  private final ConcurrentHashMap<TargetRef, Boolean> noMoreOlder = new ConcurrentHashMap<>();

  private final Set<TargetRef> loading = Collections.newSetFromMap(new ConcurrentHashMap<>());

  @NonNull private final ExecutorService exec;

  @NonNull private final OlderHistoryPager olderHistoryPager;

  /**
   * Filter which persisted lines are allowed to appear when replaying chat history.
   *
   * <p>Note: this is distinct from logging itself; it only affects history replay (prefill +
   * paging).
   */
  private boolean shouldIncludeInHistory(LogLine line) {
    if (line == null) return false;
    if (line.softIgnored() && props != null && !props.logSoftIgnoredLines()) {
      return false;
    }

    LogKind kind = line.kind();
    if (kind == null) kind = LogKind.STATUS;
    if (kind == LogKind.STATUS) {
      String from = line.fromNick();
      if (from != null) {
        String f = from.trim().toLowerCase();
        if (f.equals("join") || f.equals("mode")) {
          return false;
        }
      }
    }

    return true;
  }

  private static String historyDividerLabel(long tsEpochMs) {
    String date;
    try {
      date =
          HISTORY_DIVIDER_DATE_FMT.format(
              Instant.ofEpochMilli(tsEpochMs).atZone(ZoneId.systemDefault()).toLocalDate());
    } catch (Exception ignored) {
      date = "unknown";
    }
    // Keep it simple: a single-line divider. (Component will be inserted as an embedded Swing
    // widget.)
    return "────────  History — " + date + "  ────────";
  }

  @Override
  public boolean isEnabled() {
    return true;
  }

  @Override
  public boolean canLoadOlder(TargetRef target) {
    if (target == null) return false;
    LogCursor c = oldestCursor.get(target);
    if (c == null) return false;
    if (Boolean.TRUE.equals(noMoreOlder.get(target))) return false;
    return !loading.contains(target);
  }

  @Override
  public Single<LoadOlderResult> loadOlder(TargetRef target, int limit) {
    return Single.defer(() -> startLoadOlder(target, limit));
  }

  private Single<LoadOlderResult> startLoadOlder(TargetRef target, int limit) {
    if (target == null || limit <= 0) {
      LogCursor c = target != null ? oldestCursor.get(target) : null;
      return Single.just(emptyPage(c != null ? c : new LogCursor(0, 0), false));
    }

    LogCursor cursor = oldestCursor.get(target);
    if (cursor == null || Boolean.TRUE.equals(noMoreOlder.get(target))) {
      return Single.just(emptyPage(cursor != null ? cursor : new LogCursor(0, 0), false));
    }

    // Guard: one in-flight load per target.
    if (!loading.add(target)) {
      return Single.just(emptyPage(cursor, true));
    }

    return Single.create(
        emitter -> {
          try {
            exec.execute(() -> emitter.onSuccess(fetchOlderPageSafely(target, cursor, limit)));
          } catch (RuntimeException e) {
            // The executor refused the task, so no worker will ever release the guard.
            loading.remove(target);
            emitter.onError(e);
          }
        });
  }

  /** Fetches one page and releases the in-flight guard before the result is handed on. */
  private LoadOlderResult fetchOlderPageSafely(TargetRef target, LogCursor cursor, int limit) {
    try {
      return fetchOlderPage(target, cursor, limit);
    } catch (Exception e) {
      log.warn("Older-history fetch failed for {} / {}", target.serverId(), target.target(), e);
      return emptyPage(cursor, true);
    } finally {
      loading.remove(target);
    }
  }

  private LoadOlderResult fetchOlderPage(TargetRef target, LogCursor cursor, int limit) {
    final String serverId = target.serverId();
    final String tgt = target.target();
    final long beforeTs = cursor.tsEpochMs();
    final long beforeId = cursor.id();

    ArrayList<LogRow> rows = new ArrayList<>();
    List<LogRow> first = repo.fetchOlderRows(serverId, tgt, beforeTs, beforeId, limit);
    if (first != null && !first.isEmpty()) rows.addAll(first);

    // If nothing local, try a remote fill once, then re-query local.
    if (rows.isEmpty()) {
      boolean requested = requestRemoteHistoryAndWait(serverId, tgt, safeInstant(beforeTs), limit);
      if (requested) {
        List<LogRow> after = repo.fetchOlderRows(serverId, tgt, beforeTs, beforeId, limit);
        if (after != null && !after.isEmpty()) rows.addAll(after);
      }
    }

    if (rows.isEmpty()) {
      noMoreOlder.put(target, Boolean.TRUE);
      return emptyPage(cursor, false);
    }

    // Rows are newest-first. The oldest in this combined batch is the last.
    LogRow batchOldest = rows.get(rows.size() - 1);
    LogCursor newCursor = new LogCursor(batchOldest.line().tsEpochMs(), batchOldest.id());

    boolean hasMore = safeHasMore(serverId, tgt, newCursor);

    // If we hit the DB floor and still haven't filled the page, ask the bouncer for more.
    if (!hasMore && rows.size() < limit) {
      int missing = Math.max(1, limit - rows.size());
      boolean requested =
          requestRemoteHistoryAndWait(serverId, tgt, safeInstant(newCursor.tsEpochMs()), missing);
      if (requested) {
        List<LogRow> more =
            repo.fetchOlderRows(serverId, tgt, newCursor.tsEpochMs(), newCursor.id(), missing);
        if (more != null && !more.isEmpty()) {
          rows.addAll(more);
          LogRow combinedOldest = rows.get(rows.size() - 1);
          newCursor = new LogCursor(combinedOldest.line().tsEpochMs(), combinedOldest.id());
        }
        hasMore = safeHasMore(serverId, tgt, newCursor);
      }
    }

    // Advance cursor regardless of filtering, to avoid infinite loops.
    oldestCursor.put(target, newCursor);
    if (!hasMore) {
      noMoreOlder.put(target, Boolean.TRUE);
    } else {
      noMoreOlder.remove(target);
    }

    // Convert to chronological order (oldest-first).
    Collections.reverse(rows);
    List<LogLine> lines = new ArrayList<>(rows.size());
    for (LogRow r : rows) {
      if (r == null) continue;
      LogLine line = r.line();
      if (line == null) continue;
      if (!shouldIncludeInHistory(line)) continue;
      lines.add(line);
    }

    return new LoadOlderResult(List.copyOf(lines), newCursor, hasMore);
  }

  private static LoadOlderResult emptyPage(LogCursor cursor, boolean hasMore) {
    return new LoadOlderResult(List.of(), cursor, hasMore);
  }

  private boolean safeHasMore(String serverId, String tgt, LogCursor cursor) {
    try {
      return repo.hasOlderRows(serverId, tgt, cursor.tsEpochMs(), cursor.id());
    } catch (Exception e) {
      log.debug("Older-history hasMore check failed for {} / {}", serverId, tgt, e);
      return true;
    }
  }

  private static Instant safeInstant(long epochMs) {
    if (epochMs <= 0) return Instant.now();
    try {
      return Instant.ofEpochMilli(epochMs);
    } catch (Exception ignored) {
      return Instant.now();
    }
  }

  /**
   * This is best-effort: if the server doesn't support chathistory or no response arrives, we fail
   * open (return false) and let DB-only behavior continue.
   */
  private boolean requestRemoteHistoryAndWait(
      String serverId, String target, Instant beforeExclusive, int limit) {
    if (irc == null || ingestBus == null) return false;
    if (serverId == null || serverId.isBlank()) return false;
    if (target == null || target.isBlank()) return false;
    // CHATHISTORY is defined for channel/query targets; avoid spamming status.
    if ("status".equalsIgnoreCase(target.trim())) return false;
    if (limit <= 0) return false;

    boolean canChatHistory = false;
    boolean canZncPlayback = false;
    try {
      canChatHistory = chatHistoryFeatureSupport.isAvailable(serverId);
    } catch (Exception ignored) {
      canChatHistory = false;
    }
    try {
      canZncPlayback = chatHistoryFeatureSupport.isZncPlaybackAvailable(serverId);
    } catch (Exception ignored) {
      canZncPlayback = false;
    }

    if (!canChatHistory && !canZncPlayback) return false;

    final Duration requestTimeout = ChatHistorySettings.remoteRequestTimeout(transcripts);
    final Duration zncPlaybackTimeout = ChatHistorySettings.remoteZncPlaybackTimeout(transcripts);
    final Duration zncPlaybackWindow = ChatHistorySettings.remoteZncPlaybackWindow(transcripts);
    // ZNC playback completion is best-effort and may take longer than CHATHISTORY.
    final Duration timeout = canZncPlayback ? zncPlaybackTimeout : requestTimeout;

    try {
      var waiter = ingestBus.awaitNext(serverId, target, timeout);

      boolean requested = false;

      if (canChatHistory) {
        try {
          // Sends the CHATHISTORY request (or throws if caps weren't negotiated).
          irc.requestChatHistoryBefore(serverId, target, beforeExclusive, limit).blockingAwait();
          requested = true;
        } catch (Exception e) {
          log.debug("Remote CHATHISTORY request failed for {} / {}", serverId, target, e);
          requested = false;
        }
      }

      // Fall back to ZNC playback if CHATHISTORY isn't usable or the send failed.
      if (!requested && canZncPlayback) {
        try {
          bouncerPlayback
              .requestZncPlaybackBefore(serverId, target, beforeExclusive, zncPlaybackWindow)
              .blockingAwait();
          requested = true;
        } catch (Exception e) {
          log.debug("Remote ZNC playback request failed for {} / {}", serverId, target, e);
          requested = false;
        }
      }

      if (!requested) {
        waiter.cancel(true);
        return false;
      }

      try {
        waiter.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
      } catch (Exception e) {
        // Timeout is okay; we'll just re-query DB and return whatever we have.
        log.debug("Remote history ingest wait timed out for {} / {}", serverId, target);
      }
      return true;
    } catch (Exception e) {
      log.debug("Remote history coordination failed for {} / {}", serverId, target, e);
      return false;
    }
  }

  @Override
  public void reset(TargetRef target) {
    if (target == null) return;
    oldestCursor.remove(target);
    noMoreOlder.remove(target);
    loading.remove(target);
  }

  @Override
  public void onTargetSelected(TargetRef target) {
    if (target == null) return;
    if (target.isUiOnly()) return;

    // Don't preload the same target multiple times during a single app run.
    // (Prevents duplicate inserts when users re-select the same node.)
    if (oldestCursor.containsKey(target)) return;

    int limit = 100;
    try {
      limit = transcripts.chatHistoryInitialLoadLines();
    } catch (Exception ignored) {
      limit = 100;
    }
    if (limit <= 0) return;

    final int limitFinal = limit;

    // If the transcript already has content, avoid re-inserting the most recent DB rows
    // (which will include lines from *this* session). Instead, only fetch rows strictly
    // older than what the user already has on screen.
    final java.util.OptionalLong earliestExistingTs = transcripts.earliestTimestampEpochMs(target);

    // NOTE: We intentionally do *not* require an empty transcript.
    // In practice, live join/mode/status lines can arrive quickly and make the transcript non-empty
    // before the async history fetch completes, which would otherwise race and skip history
    // entirely.
    // We prepend history at the top so chronology remains correct.

    final String serverId = target.serverId();
    final String tgt = target.target();

    exec.execute(
        () -> {
          List<LogRow> rows;
          LogCursor cursorCandidate;
          boolean hasMore;
          try {
            if (earliestExistingTs.isPresent()) {
              long beforeTs = earliestExistingTs.getAsLong();
              // beforeId=0 => exclude rows at exactly beforeTs, ensuring we only get strictly
              // older.
              rows = repo.fetchOlderRows(serverId, tgt, beforeTs, 0L, limitFinal);
            } else {
              rows = repo.fetchRecentRows(serverId, tgt, limitFinal);
            }
          } catch (Exception e) {
            log.warn("History fetch failed for {} / {}", serverId, tgt, e);
            return;
          }

          if (rows == null || rows.isEmpty()) {
            // Prevent repeated selection events (e.g. UI refreshes) from later causing a confusing
            // "History" divider when there isn't actually any older history to insert.
            if (earliestExistingTs.isPresent()) {
              oldestCursor.put(target, new LogCursor(earliestExistingTs.getAsLong(), 0L));
              noMoreOlder.put(target, Boolean.TRUE);
            }
            return;
          }

          // Oldest in this batch is the last (since newest-first ordering).
          LogRow batchOldest = rows.get(rows.size() - 1);
          cursorCandidate = new LogCursor(batchOldest.line().tsEpochMs(), batchOldest.id());

          try {
            hasMore =
                repo.hasOlderRows(serverId, tgt, cursorCandidate.tsEpochMs(), cursorCandidate.id());
          } catch (Exception e) {
            log.debug("Initial-history hasMore check failed for {} / {}", serverId, tgt, e);
            hasMore = true;
          }

          // Convert to lines in chronological order (oldest-first).
          Collections.reverse(rows);
          List<LogLine> lines = new ArrayList<>(rows.size());
          for (LogRow r : rows) {
            if (r == null) continue;
            LogLine line = r.line();
            if (line == null) continue;
            if (!shouldIncludeInHistory(line)) continue;
            lines.add(line);
          }

          final boolean hasMoreFinal = hasMore;
          final LogCursor cursorCandidateFinal = cursorCandidate;
          final List<LogLine> linesFinal = List.copyOf(lines);
          SwingUtilities.invokeLater(
              () -> {
                try {
                  // If older rows exist beyond this batch, render the in-transcript paging control
                  // first,
                  // so history gets inserted *below* it.
                  if (hasMoreFinal) {
                    try {
                      transcripts.ensureLoadOlderMessagesControl(target);
                      installLoadOlderHandler(target);
                    } catch (Exception ignored) {
                    }
                  }

                  int insertAt = hasMoreFinal ? transcripts.loadOlderInsertOffset(target) : 0;
                  long startedNs = System.nanoTime();
                  if (linesFinal.size() <= INITIAL_PREFILL_FAST_PATH_MAX_LINES) {
                    log.debug(
                        "[history] initial-prefill start target={} mode=small-batch lines={} hasMore={} "
                            + "forceDeferRichText=true maxFastPathLines={}",
                        target,
                        linesFinal.size(),
                        hasMoreFinal,
                        INITIAL_PREFILL_FAST_PATH_MAX_LINES);
                    transcripts.beginHistoryInsertBatch(target, true);
                    try {
                      int pos = insertAt;
                      int inserted = 0;
                      long newestHistoryTs = 0L;
                      for (LogLine line : linesFinal) {
                        pos = HistoryLineInserter.insertAt(transcripts, target, pos, line);
                        inserted++;
                        newestHistoryTs = line.tsEpochMs();
                      }
                      finishInitialPrefill(
                          target,
                          pos,
                          inserted,
                          newestHistoryTs,
                          hasMoreFinal,
                          cursorCandidateFinal,
                          "small-batch",
                          1,
                          startedNs);
                    } finally {
                      try {
                        transcripts.endHistoryInsertBatch(target);
                      } catch (Exception ignored) {
                      }
                    }
                    return;
                  }

                  int chunkSize = ChatHistorySettings.loadOlderChunkSize(transcripts);
                  int chunkDelayMs = ChatHistorySettings.loadOlderChunkDelayMs(transcripts);
                  int chunkEdtBudgetMs = ChatHistorySettings.loadOlderChunkEdtBudgetMs(transcripts);
                  log.debug(
                      "[history] initial-prefill start target={} mode=chunked lines={} hasMore={} "
                          + "chunkSize={} chunkDelayMs={} chunkBudgetMs={} forceDeferRichText=true",
                      target,
                      linesFinal.size(),
                      hasMoreFinal,
                      chunkSize,
                      chunkDelayMs,
                      chunkEdtBudgetMs);
                  transcripts.beginHistoryInsertBatch(target, true);
                  prependInitialLinesInChunks(
                      target,
                      linesFinal,
                      0,
                      insertAt,
                      0,
                      0L,
                      hasMoreFinal,
                      cursorCandidateFinal,
                      chunkSize,
                      chunkDelayMs,
                      chunkEdtBudgetMs,
                      1,
                      startedNs,
                      0L,
                      -1);
                } catch (Exception e) {
                  log.debug("History replay error for {} / {}", serverId, tgt, e);
                }
              });
        });
  }

  private void prependInitialLinesInChunks(
      TargetRef target,
      List<LogLine> lines,
      int nextIndexInclusive,
      int insertAt,
      int insertedSoFar,
      long newestHistoryTs,
      boolean hasMore,
      LogCursor cursorCandidate,
      int chunkSize,
      int chunkDelayMs,
      int chunkEdtBudgetMs,
      int chunkNumber,
      long startedNs,
      long prevChunkEndNs,
      int prevPlannedDelayMs) {
    if (!SwingUtilities.isEventDispatchThread()) {
      SwingUtilities.invokeLater(
          () ->
              prependInitialLinesInChunks(
                  target,
                  lines,
                  nextIndexInclusive,
                  insertAt,
                  insertedSoFar,
                  newestHistoryTs,
                  hasMore,
                  cursorCandidate,
                  chunkSize,
                  chunkDelayMs,
                  chunkEdtBudgetMs,
                  chunkNumber,
                  startedNs,
                  prevChunkEndNs,
                  prevPlannedDelayMs));
      return;
    }

    boolean finished = false;
    try {
      int maxLines = Math.max(1, chunkSize);
      long budgetNs = HistoryChunking.chunkBudgetNs(chunkEdtBudgetMs);
      int minLinesBeforeBudget =
          HistoryChunking.minLinesBeforeBudget(maxLines, MIN_LOAD_OLDER_LINES_PER_CHUNK);
      long chunkStartNs = System.nanoTime();
      long sincePrevChunkMs = -1L;
      if (prevChunkEndNs > 0L && chunkStartNs >= prevChunkEndNs) {
        sincePrevChunkMs = TimeUnit.NANOSECONDS.toMillis(chunkStartNs - prevChunkEndNs);
      }
      long delayOvershootMs = -1L;
      if (sincePrevChunkMs >= 0L && prevPlannedDelayMs >= 0) {
        delayOvershootMs = Math.max(0L, sincePrevChunkMs - prevPlannedDelayMs);
      }
      long deadlineNs = chunkStartNs + budgetNs;
      int nextIndex = Math.max(0, nextIndexInclusive);
      int safeInsertAt = Math.max(0, insertAt);
      int inserted = Math.max(0, insertedSoFar);
      long newestTs = newestHistoryTs;
      int insertedThisChunk = 0;

      while (nextIndex < lines.size() && insertedThisChunk < maxLines) {
        LogLine line = lines.get(nextIndex);
        safeInsertAt = HistoryLineInserter.insertAt(transcripts, target, safeInsertAt, line);
        nextIndex++;
        inserted++;
        insertedThisChunk++;
        newestTs = line != null ? line.tsEpochMs() : newestTs;
        if (insertedThisChunk >= minLinesBeforeBudget && System.nanoTime() >= deadlineNs) break;
      }

      long chunkEndNs = System.nanoTime();
      long elapsedNs = Math.max(0L, chunkEndNs - chunkStartNs);
      int nextDelayMs = HistoryChunking.effectiveInterChunkDelayMs(chunkDelayMs, elapsedNs);
      int remaining = Math.max(0, lines.size() - nextIndex);
      long chunkElapsedMs = Math.max(0L, TimeUnit.NANOSECONDS.toMillis(Math.max(0L, elapsedNs)));
      if (log.isTraceEnabled()) {
        log.trace(
            "[history] initial-prefill chunk target={} chunk={} insertedThisChunk={} insertedTotal={} "
                + "remaining={} chunkElapsedMs={} sincePrevChunkMs={} prevPlannedDelayMs={} "
                + "delayOvershootMs={} nextDelayMs={} budgetMs={} maxLines={}",
            target,
            chunkNumber,
            insertedThisChunk,
            inserted,
            remaining,
            chunkElapsedMs,
            sincePrevChunkMs,
            prevPlannedDelayMs,
            delayOvershootMs,
            nextDelayMs,
            Math.max(1, Math.min(33, chunkEdtBudgetMs)),
            maxLines);
      }

      if (nextIndex < lines.size()) {
        final int nextIndexFinal = nextIndex;
        final int nextInsertAt = safeInsertAt;
        final int nextInserted = inserted;
        final long nextNewestTs = newestTs;
        HistoryChunking.scheduleNextChunk(
            nextDelayMs,
            () ->
                prependInitialLinesInChunks(
                    target,
                    lines,
                    nextIndexFinal,
                    nextInsertAt,
                    nextInserted,
                    nextNewestTs,
                    hasMore,
                    cursorCandidate,
                    chunkSize,
                    chunkDelayMs,
                    chunkEdtBudgetMs,
                    chunkNumber + 1,
                    startedNs,
                    chunkEndNs,
                    nextDelayMs));
        return;
      }

      finished = true;
      finishInitialPrefill(
          target,
          safeInsertAt,
          inserted,
          newestTs,
          hasMore,
          cursorCandidate,
          "chunked",
          chunkNumber,
          startedNs);
    } catch (Exception e) {
      finished = true;
      log.debug("Chunked initial history replay failed for {}", target, e);
    } finally {
      if (!finished) return;
      try {
        transcripts.endHistoryInsertBatch(target);
      } catch (Exception ignored) {
      }
    }
  }

  private void finishInitialPrefill(
      TargetRef target,
      int pos,
      int inserted,
      long newestHistoryTs,
      boolean hasMore,
      LogCursor cursorCandidate,
      String mode,
      int chunks,
      long startedNs) {
    if (inserted > 0) {
      try {
        String label = historyDividerLabel(newestHistoryTs);
        boolean hasAfter = transcripts.hasContentAfterOffset(target, pos);
        log.debug(
            "[history] {} insertedHistoryLines={} posAfter={} hasAfter={} divider={}",
            target,
            inserted,
            pos,
            hasAfter,
            hasAfter ? "insert" : "pending");
        if (hasAfter) {
          transcripts.ensureHistoryDivider(target, pos, label);
        } else {
          // If there's nothing below the history we just inserted (e.g., transcript rebuild),
          // defer the divider until the next live append.
          transcripts.markHistoryDividerPending(target, label);
        }
      } catch (Exception ignored) {
      }
    }

    oldestCursor.put(target, cursorCandidate);
    if (!hasMore) {
      noMoreOlder.put(target, Boolean.TRUE);
    } else {
      noMoreOlder.remove(target);
    }

    long elapsedMs =
        Math.max(0L, TimeUnit.NANOSECONDS.toMillis(Math.max(0L, System.nanoTime() - startedNs)));
    log.debug(
        "[history] initial-prefill done target={} mode={} lines={} chunks={} elapsedMs={} hasMore={}",
        target,
        mode,
        inserted,
        Math.max(1, chunks),
        elapsedMs,
        hasMore);
  }

  private boolean isTranscriptEmpty(TargetRef target) {
    try {
      return transcripts.document(target).getLength() == 0;
    } catch (Exception e) {
      return false;
    }
  }

  private void replayLine(TargetRef target, LogLine line) {
    if (line == null) return;

    if (!shouldIncludeInHistory(line)) return;

    boolean outgoing = line.outgoingLocalEcho() || line.direction() == LogDirection.OUT;
    String messageId = HistoryLineInserter.extractMessageId(line.metaJson());
    Map<String, String> ircv3Tags = Map.of();

    LogKind kind = line.kind();
    if (kind == null) kind = LogKind.STATUS;

    switch (kind) {
      case CHAT ->
          transcripts.appendChatFromHistory(
              target,
              line.fromNick(),
              line.text(),
              outgoing,
              line.tsEpochMs(),
              messageId,
              ircv3Tags);
      case ACTION ->
          transcripts.appendActionFromHistory(
              target,
              line.fromNick(),
              line.text(),
              outgoing,
              line.tsEpochMs(),
              messageId,
              ircv3Tags);
      case NOTICE ->
          transcripts.appendNoticeFromHistory(
              target, line.fromNick(), line.text(), line.tsEpochMs(), messageId, ircv3Tags);
      case STATUS ->
          transcripts.appendStatusFromHistory(
              target, line.fromNick(), line.text(), line.tsEpochMs());
      case ERROR ->
          transcripts.appendErrorFromHistory(
              target, line.fromNick(), line.text(), line.tsEpochMs());
      case PRESENCE -> transcripts.appendPresenceFromHistory(target, line.text(), line.tsEpochMs());
      case SPOILER ->
          transcripts.appendSpoilerChatFromHistory(
              target, line.fromNick(), line.text(), line.tsEpochMs());
    }
  }

  /**
   * Wire the in-transcript "Load older messages…" control to the history paging API.
   *
   * <p>This runs on the EDT.
   */
  private void installLoadOlderHandler(TargetRef target) {
    if (target == null) return;

    final Component control = transcripts.ensureLoadOlderMessagesControl(target);

    // Ensure READY state when installed.
    transcripts.setLoadOlderMessagesControlState(target, LoadOlderControlState.READY);

    transcripts.setLoadOlderMessagesControlHandler(
        target, olderHistoryPager.handler(this, target, control, DEFAULT_PAGE_SIZE, null));
  }
}

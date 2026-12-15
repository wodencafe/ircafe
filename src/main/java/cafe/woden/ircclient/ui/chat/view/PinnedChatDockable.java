package cafe.woden.ircclient.ui.chat.view;

import cafe.woden.ircclient.app.api.Ircv3ReadMarkerFeatureSupport;
import cafe.woden.ircclient.app.commands.SlashCommandPresentationCatalog;
import cafe.woden.ircclient.app.translation.MessageTranslationDispatcher;
import cafe.woden.ircclient.app.translation.MessageTranslationLanguageCatalogSupport;
import cafe.woden.ircclient.app.translation.MessageTranslationSettingsBus;
import cafe.woden.ircclient.app.translation.OutboundMessageTranslationService;
import cafe.woden.ircclient.app.translation.spi.MessageTranslationLanguage;
import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.config.api.InstalledPluginsPort;
import cafe.woden.ircclient.irc.port.IrcTypingPort;
import cafe.woden.ircclient.logging.history.ChatHistoryService;
import cafe.woden.ircclient.logging.viewer.ChatRedactionAuditService;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.CommandHistoryStore;
import cafe.woden.ircclient.ui.backend.BackendUiProfile;
import cafe.woden.ircclient.ui.bus.ActiveInputRouter;
import cafe.woden.ircclient.ui.bus.OutboundLineBus;
import cafe.woden.ircclient.ui.chat.MessageReactionToggleSupport;
import cafe.woden.ircclient.ui.chat.transcript.ChatTranscriptStore;
import cafe.woden.ircclient.ui.chat.transcript.message.MessageTranslationSource;
import cafe.woden.ircclient.ui.coordinator.MessageActionCapabilityPolicy;
import cafe.woden.ircclient.ui.input.MessageInputPanel;
import cafe.woden.ircclient.ui.input.OutboundMessageTranslationDialog;
import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.settings.UiSettingsBus;
import cafe.woden.ircclient.ui.settings.spellcheck.SpellcheckSettingsBus;
import cafe.woden.ircclient.ui.util.ChatRedactedMessageRevealSupport;
import cafe.woden.ircclient.ui.util.ChatTranscriptContextMenuDecorator;
import io.github.andrewauclair.moderndocking.Dockable;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A pinned chat view which shares the transcript document with the main chat, but can be
 * split/undocked into its own window.
 *
 * <p>We are intentionally NOT doing the "context-aware outbound" refactor yet. For now, sending
 * from a pinned dock activates the target first, then emits the raw line into the shared outbound
 * bus.
 */
public class PinnedChatDockable extends ChatViewPanel implements Dockable, AutoCloseable {

  private static final Logger log = LoggerFactory.getLogger(PinnedChatDockable.class);
  private static final UiMessages MESSAGES = UiMessages.bundledDefaults();

  private final java.util.concurrent.atomic.AtomicBoolean typingUnavailableWarned =
      new java.util.concurrent.atomic.AtomicBoolean(false);

  private static final long READ_MARKER_SEND_COOLDOWN_MS = 3000L;

  private final TargetRef target;
  private final ChatTranscriptStore transcripts;
  private final ChatHistoryService chatHistoryService;
  private final ChatRedactionAuditService redactionAuditService;
  private final InstalledPluginsPort installedPluginsPort;
  private final String persistentId;

  private boolean followTail = true;
  private int savedScrollValue = 0;
  private long lastReadMarkerSentAtMs = 0L;

  private final Consumer<TargetRef> activate;
  private final OutboundLineBus outboundBus;
  private final IrcTypingPort typingPort;
  private final Ircv3ReadMarkerFeatureSupport readMarkerFeatureSupport;
  private final MessageActionCapabilityPolicy messageActionCapabilityPolicy;
  private final MessageTranslationDispatcher messageTranslationDispatcher;
  private final MessageTranslationSettingsBus translationSettingsBus;
  private final OutboundMessageTranslationService outboundMessageTranslationService;
  private final PropertyChangeListener translationSettingsListener =
      this::onTranslationSettingsChanged;
  private final Function<String, String> currentNickLookup;
  private final BiConsumer<TargetRef, String> onDraftChanged;
  private final BiConsumer<TargetRef, String> onClosed;
  private Function<String, JPopupMenu> nickContextMenuProvider;

  private final ActiveInputRouter activeInputRouter;

  private final MessageInputPanel inputPanel;
  private final CompositeDisposable disposables = new CompositeDisposable();
  private final TopicPanel topicPanel = new TopicPanel();
  private final JSplitPane topicSplit;
  private static final int TOPIC_DIVIDER_SIZE = 6;
  private static final int DEFAULT_TOPIC_HEIGHT_PX = 58;
  private static final int MIN_TOPIC_HEIGHT_PX = 40;
  private static final int MAX_TOPIC_HEIGHT_PX = 200;
  private int lastTopicHeightPx = DEFAULT_TOPIC_HEIGHT_PX;
  private boolean topicVisible = false;
  private IntConsumer topicHeightChanged = heightPx -> {};

  public PinnedChatDockable(
      TargetRef target,
      ChatTranscriptStore transcripts,
      UiSettingsBus settingsBus,
      SpellcheckSettingsBus spellcheckSettingsBus,
      ChatHistoryService chatHistoryService,
      CommandHistoryStore historyStore,
      Consumer<TargetRef> activate,
      OutboundLineBus outboundBus,
      IrcTypingPort typingPort,
      Ircv3ReadMarkerFeatureSupport readMarkerFeatureSupport,
      MessageActionCapabilityPolicy messageActionCapabilityPolicy,
      MessageTranslationDispatcher messageTranslationDispatcher,
      MessageTranslationSettingsBus translationSettingsBus,
      OutboundMessageTranslationService outboundMessageTranslationService,
      ChatRedactionAuditService redactionAuditService,
      Function<String, BackendUiProfile> backendUiProfileProvider,
      Function<String, String> currentNickLookup,
      ActiveInputRouter activeInputRouter,
      SlashCommandPresentationCatalog slashCommandPresentationCatalog,
      InstalledPluginsPort installedPluginsPort,
      BiConsumer<TargetRef, String> onDraftChanged,
      BiConsumer<TargetRef, String> onClosed) {
    super(settingsBus);
    this.target = target;
    this.transcripts = transcripts;
    this.chatHistoryService = chatHistoryService;
    this.redactionAuditService =
        Objects.requireNonNull(redactionAuditService, "redactionAuditService");
    this.installedPluginsPort =
        Objects.requireNonNull(installedPluginsPort, "installedPluginsPort");
    this.activate = activate;
    this.outboundBus = outboundBus;
    this.typingPort = Objects.requireNonNull(typingPort, "typingPort");
    this.readMarkerFeatureSupport =
        Objects.requireNonNull(readMarkerFeatureSupport, "readMarkerFeatureSupport");
    this.messageActionCapabilityPolicy =
        Objects.requireNonNull(messageActionCapabilityPolicy, "messageActionCapabilityPolicy");
    this.messageTranslationDispatcher = messageTranslationDispatcher;
    this.translationSettingsBus = translationSettingsBus;
    this.outboundMessageTranslationService = outboundMessageTranslationService;
    this.currentNickLookup = Objects.requireNonNullElse(currentNickLookup, serverId -> "");
    this.activeInputRouter = activeInputRouter;
    this.onDraftChanged = onDraftChanged;
    this.onClosed = onClosed;
    // Use a folded key so "##Llamas" and "##llamas" resolve to the same persistent dock id.
    this.persistentId = "chat-pinned:" + b64(target.serverId()) + ":" + b64(target.key());

    setName(getTabText());
    setDocument(transcripts.document(target));
    remove(scroll);
    topicSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, topicPanel, scroll);
    topicSplit.setResizeWeight(0.0);
    topicSplit.setBorder(null);
    topicSplit.setOneTouchExpandable(true);
    topicPanel.setMinimumSize(new Dimension(0, 0));
    topicPanel.setPreferredSize(new Dimension(10, lastTopicHeightPx));
    topicSplit.addPropertyChangeListener(
        JSplitPane.DIVIDER_LOCATION_PROPERTY,
        evt -> {
          if (!topicVisible) return;
          Object v = evt.getNewValue();
          if (v instanceof Integer i) {
            int normalized = normalizeTopicHeightPx(i);
            if (normalized == lastTopicHeightPx) return;
            lastTopicHeightPx = normalized;
            topicHeightChanged.accept(normalized);
          }
        });
    add(topicSplit, BorderLayout.CENTER);
    hideTopicPanel();

    // Context menu: Clear (buffer only) + Reload recent history (clear + reload from DB/bouncer).
    setTranscriptContextMenuActions(
        () -> {
          try {
            if (this.target == null || this.target.isUiOnly()) return;
            transcripts.clearTarget(this.target);
          } catch (Exception ignored) {
          }
        },
        () -> {
          try {
            if (this.target == null || this.target.isUiOnly()) return;
            if (chatHistoryService != null && chatHistoryService.canReloadRecent(this.target)) {
              chatHistoryService.reloadRecent(this.target);
            }
          } catch (Exception ignored) {
          }
        });
    setTranscriptTranslationContextMenuActions(
        this::translateContextActionVisible,
        this::translateContextActionEnabled,
        this::translationLanguageChoices,
        this::onTranslateMessageRequested);

    // Input panel embedded in the pinned view.
    this.inputPanel =
        new MessageInputPanel(
            settingsBus,
            historyStore,
            spellcheckSettingsBus,
            slashCommandPresentationCatalog,
            this.installedPluginsPort);
    BackendUiProfile initialProfile =
        backendUiProfileProvider == null
            ? BackendUiProfile.ircOnly(target.serverId())
            : backendUiProfileProvider.apply(target.serverId());
    this.inputPanel.setBackendUiProfile(initialProfile);
    this.inputPanel.setQuickReactionCommandResolver(
        (ircTarget, messageId, reactionToken) -> {
          String expectedTarget = Objects.toString(ircTarget, "").trim();
          if (!expectedTarget.isEmpty() && !Objects.equals(this.target.target(), expectedTarget)) {
            return "";
          }
          return MessageReactionToggleSupport.resolveCommand(
              this.target,
              messageId,
              reactionToken,
              false,
              transcripts,
              this.messageActionCapabilityPolicy,
              this.currentNickLookup);
        });
    configureOutboundInputTranslation();
    add(inputPanel, BorderLayout.SOUTH);

    // Persist draft text continuously so closing/undocking doesn't lose the latest draft.
    inputPanel.setOnDraftChanged(
        draft -> {
          try {
            if (this.onDraftChanged != null) {
              this.onDraftChanged.accept(this.target, draft == null ? "" : draft);
            }
          } catch (Exception ignored) {
          }
        });
    inputPanel.setOnTypingStateChanged(this::onLocalTypingStateChanged);

    if (this.activeInputRouter != null) {
      inputPanel.setOnActivated(
          () -> {
            this.activeInputRouter.activate(inputPanel);
            if (activate != null) {
              activate.accept(target);
            }
          });
    }

    // Forward outbound lines into the shared bus, but first activate this target so
    // existing "active target" based app logic continues to work.
    disposables.add(
        inputPanel
            .outboundMessages()
            .subscribe(
                line -> {
                  armTailPinOnNextAppendIfAtBottom();
                  if (activeInputRouter != null) {
                    activeInputRouter.activate(inputPanel);
                  }
                  if (activate != null) {
                    activate.accept(target);
                  }
                  if (outboundBus != null) {
                    outboundBus.emit(line);
                  }
                },
                err -> {
                  // Never crash UI because outbound stream had an error.
                }));

    refreshTypingSignalAvailability();
    SwingUtilities.invokeLater(this::applyReadMarkerViewState);
  }

  /** Enable/disable the embedded input bar. */
  public void setInputEnabled(boolean enabled) {
    inputPanel.setInputEnabled(enabled);
    if (!enabled) {
      inputPanel.setTypingSignalAvailable(false);
    } else {
      refreshTypingSignalAvailability();
    }
  }

  /** Update the nick completion list for the embedded input bar. */
  public void setNickCompletions(List<String> nicks) {
    inputPanel.setNickCompletions(nicks);
  }

  /** Restore draft text for this pinned dock (e.g., when reopening). */
  public void setDraftText(String text) {
    inputPanel.setDraftText(text);
  }

  /** Read current draft text for persistence. */
  public String getDraftText() {
    return inputPanel.getDraftText();
  }

  public void setTopic(String topic) {
    if (target == null || !target.isChannel()) {
      topicPanel.setTopic("", "");
      hideTopicPanel();
      return;
    }

    String sanitized = sanitizeTopic(topic).trim();
    if (sanitized.isEmpty()) {
      topicPanel.setTopic(target.target(), "");
      hideTopicPanel();
      return;
    }

    topicPanel.setTopic(target.target(), sanitized);
    showTopicPanel();
  }

  public int topicPanelHeightPx() {
    return lastTopicHeightPx;
  }

  public void setTopicPanelHeightPx(int heightPx) {
    lastTopicHeightPx = normalizeTopicHeightPx(heightPx);
    if (!topicVisible) return;
    topicSplit.setDividerLocation(lastTopicHeightPx);
    revalidate();
    repaint();
  }

  public void setOnTopicPanelHeightChanged(IntConsumer listener) {
    topicHeightChanged = listener != null ? listener : heightPx -> {};
  }

  public void setNickContextMenuProvider(Function<String, JPopupMenu> provider) {
    nickContextMenuProvider = provider;
  }

  @Override
  protected JPopupMenu nickContextMenuFor(String nick) {
    return nickContextMenuProvider == null ? null : nickContextMenuProvider.apply(nick);
  }

  @Override
  protected void onTranscriptClicked() {
    if (activeInputRouter != null) {
      activeInputRouter.activate(inputPanel);
    }
    if (activate != null) {
      activate.accept(target);
    }
    inputPanel.focusInput();
  }

  public void showTypingIndicator(String nick, String state) {
    if (nick == null || nick.isBlank()) return;
    boolean atBottomBefore = isTranscriptAtBottom();
    if (atBottomBefore) {
      armTailPinOnNextAppendIfAtBottom();
    }
    boolean typingBannerVisibilityChanged = inputPanel.showRemoteTypingIndicator(nick, state);
    repinAfterInputAreaGeometryChange(atBottomBefore, typingBannerVisibilityChanged);
  }

  public void clearTypingIndicator() {
    boolean atBottomBefore = isTranscriptAtBottom();
    if (atBottomBefore) {
      armTailPinOnNextAppendIfAtBottom();
    }
    boolean typingBannerVisibilityChanged = inputPanel.clearRemoteTypingIndicator();
    repinAfterInputAreaGeometryChange(atBottomBefore, typingBannerVisibilityChanged);
  }

  private void repinAfterInputAreaGeometryChange(
      boolean atBottomBefore, boolean inputAreaChangedHeight) {
    if (!inputAreaChangedHeight) return;
    if (!atBottomBefore && !isFollowTail()) return;
    SwingUtilities.invokeLater(this::scrollToBottom);
  }

  public void refreshTypingSignalAvailability() {
    boolean available = false;
    if (target != null && !target.isStatus() && !target.isUiOnly()) {
      try {
        available = typingPort.isTypingAvailable(target.serverId());
      } catch (Exception ignored) {
      }
    }
    inputPanel.setTypingSignalAvailable(available);
  }

  public boolean normalizeIrcv3DraftForCapabilities(
      boolean replySupported, boolean reactSupported) {
    return inputPanel.normalizeIrcv3DraftForCapabilities(replySupported, reactSupported);
  }

  @Override
  protected boolean replyContextActionVisible() {
    if (target == null || target.isStatus() || target.isUiOnly()) return false;
    return messageActionCapabilityPolicy.canReply(target.serverId());
  }

  @Override
  protected boolean reactContextActionVisible() {
    if (target == null || target.isStatus() || target.isUiOnly()) return false;
    return messageActionCapabilityPolicy.canReact(target.serverId());
  }

  @Override
  protected boolean unreactContextActionVisible() {
    if (target == null || target.isStatus() || target.isUiOnly()) return false;
    return messageActionCapabilityPolicy.canUnreact(target.serverId());
  }

  @Override
  protected boolean editContextActionVisible() {
    if (target == null || target.isStatus() || target.isUiOnly()) return false;
    return isMessageEditSupportedForServer(target.serverId());
  }

  @Override
  protected boolean redactContextActionVisible() {
    if (target == null || target.isStatus() || target.isUiOnly()) return false;
    return isMessageRedactionSupportedForServer(target.serverId());
  }

  @Override
  protected boolean loadNewerHistoryContextActionVisible() {
    if (target == null || target.isStatus() || target.isUiOnly()) return false;
    return isLoadNewerHistorySupportedForServer(target.serverId());
  }

  @Override
  protected boolean loadAroundMessageContextActionVisible() {
    if (target == null || target.isStatus() || target.isUiOnly()) return false;
    return isChatHistorySupportedForServer(target.serverId());
  }

  private List<ChatTranscriptContextMenuDecorator.TranslationLanguageChoice>
      translationLanguageChoices() {
    return outboundTranslationTargetLanguages().stream()
        .map(
            language ->
                new ChatTranscriptContextMenuDecorator.TranslationLanguageChoice(
                    language.code(), language.label() + " (" + language.code() + ")"))
        .toList();
  }

  private void configureOutboundInputTranslation() {
    inputPanel.setOnOutboundTranslationRequested(this::onOutboundTranslationRequested);
    if (translationSettingsBus != null) {
      translationSettingsBus.addListener(translationSettingsListener);
    }
    refreshOutboundTranslationButtonVisibility();
  }

  private void onTranslationSettingsChanged(PropertyChangeEvent evt) {
    if (!MessageTranslationSettingsBus.PROP_TRANSLATION_SETTINGS.equals(evt.getPropertyName())) {
      return;
    }
    SwingUtilities.invokeLater(this::refreshOutboundTranslationButtonVisibility);
  }

  private void refreshOutboundTranslationButtonVisibility() {
    if (inputPanel == null) {
      return;
    }
    IrcProperties.Client.Translation settings =
        translationSettingsBus != null ? translationSettingsBus.get() : null;
    boolean visible =
        settings != null && settings.enabled() && outboundMessageTranslationService != null;
    inputPanel.setOutboundTranslationActionVisible(visible);
  }

  private void onOutboundTranslationRequested() {
    IrcProperties.Client.Translation settings =
        translationSettingsBus != null ? translationSettingsBus.get() : null;
    if (settings == null || !settings.enabled() || outboundMessageTranslationService == null) {
      refreshOutboundTranslationButtonVisibility();
      return;
    }
    if (target == null || target.isUiOnly()) {
      JOptionPane.showMessageDialog(
          this,
          MESSAGES.text("chatDock.outboundTranslation.noTarget.message"),
          MESSAGES.text("chatDock.outboundTranslation.title"),
          JOptionPane.WARNING_MESSAGE);
      return;
    }
    String draft = inputPanel.getDraftText();
    if (Objects.toString(draft, "").isBlank()) {
      JOptionPane.showMessageDialog(
          this,
          MESSAGES.text("chatDock.outboundTranslation.emptyDraft.message"),
          MESSAGES.text("chatDock.outboundTranslation.title"),
          JOptionPane.INFORMATION_MESSAGE);
      return;
    }
    if (activeInputRouter != null) {
      activeInputRouter.activate(inputPanel);
    }
    if (activate != null) {
      activate.accept(target);
    }

    OutboundMessageTranslationDialog.showDialog(
        this,
        draft,
        outboundTranslationTargetLanguages(),
        settings.targetLanguage(),
        language -> outboundMessageTranslationService.translateDraft(target, draft, language),
        translated -> {
          inputPanel.setDraftText(translated);
          inputPanel.focusInput();
        });
  }

  private List<MessageTranslationLanguage> outboundTranslationTargetLanguages() {
    IrcProperties.Client.Translation settings =
        translationSettingsBus != null ? translationSettingsBus.get() : null;
    return MessageTranslationLanguageCatalogSupport.availableTargets(
        settings, installedPluginsPort);
  }

  @Override
  protected boolean translateContextActionVisible() {
    return target != null && !target.isUiOnly();
  }

  protected boolean translateContextActionEnabled() {
    IrcProperties.Client.Translation settings =
        translationSettingsBus != null ? translationSettingsBus.get() : null;
    return settings != null
        && settings.enabled()
        && messageTranslationDispatcher != null
        && target != null
        && !target.isUiOnly();
  }

  @Override
  protected void onTranslateMessageRequested(String messageId, String targetLanguage) {
    if (messageTranslationDispatcher == null) {
      log.warn("[translation] pinned manual request ignored because dispatcher is unavailable");
      return;
    }
    if (target == null || target.isUiOnly()) {
      log.warn("[translation] pinned manual request ignored because target is unavailable");
      return;
    }
    String msgId = Objects.toString(messageId, "").trim();
    String language = Objects.toString(targetLanguage, "").trim();
    if (msgId.isBlank() || language.isBlank()) {
      log.warn(
          "[translation] pinned manual request ignored because msgid or target language is blank");
      return;
    }

    MessageTranslationSource source = transcripts.translationSourceById(target, msgId);
    if (source == null || Objects.toString(source.text(), "").isBlank()) {
      log.warn(
          "[translation] pinned manual request ignored because transcript source is missing target={} msgid={}",
          target,
          msgId);
      return;
    }
    Instant at =
        source.epochMs() == null || source.epochMs() <= 0
            ? Instant.now()
            : Instant.ofEpochMilli(source.epochMs());
    boolean scheduled =
        messageTranslationDispatcher.requestManualMessageTranslation(
            target, at, source.fromNick(), msgId, source.text(), language);
    if (!scheduled) {
      log.warn(
          "[translation] pinned manual request was not scheduled target={} msgid={} targetLanguage={}",
          target,
          msgId,
          language);
    }
  }

  @Override
  protected void onLoadNewerHistoryRequested() {
    if (!loadNewerHistoryContextActionVisible()) return;
    if (isChatHistorySupportedForServer(target.serverId())) {
      emitHistoryCommand(buildChatHistoryLatestCommand());
      return;
    }
    if (chatHistoryService != null && chatHistoryService.canReloadRecent(target)) {
      chatHistoryService.reloadRecent(target);
    }
  }

  @Override
  protected void onLoadContextAroundMessageRequested(String messageId) {
    if (!loadAroundMessageContextActionVisible()) return;
    String line = buildChatHistoryAroundByMsgIdCommand(messageId);
    if (line.isBlank()) return;
    emitHistoryCommand(line);
  }

  @Override
  protected void onReplyToMessageRequested(String messageId) {
    if (!replyContextActionVisible()) return;
    String msgId = Objects.toString(messageId, "").trim();
    if (msgId.isEmpty()) return;
    if (activeInputRouter != null) {
      activeInputRouter.activate(inputPanel);
    }
    if (activate != null) {
      activate.accept(target);
    }
    String preview = transcripts.messagePreviewById(target, msgId);
    Runnable jumpAction =
        () -> {
          int offset = transcripts.messageOffsetById(target, msgId);
          if (offset >= 0) {
            setFollowTail(false);
            scrollToTranscriptOffset(offset);
            return;
          }
          String line = buildChatHistoryAroundByMsgIdCommand(msgId);
          if (!line.isBlank()) {
            emitHistoryCommand(line);
          }
        };
    inputPanel.beginReplyCompose(target.target(), msgId, preview, jumpAction);
    inputPanel.focusInput();
  }

  @Override
  protected void onReactToMessageRequested(String messageId) {
    if (!reactContextActionVisible()) return;
    String msgId = Objects.toString(messageId, "").trim();
    if (msgId.isEmpty()) return;
    if (activeInputRouter != null) {
      activeInputRouter.activate(inputPanel);
    }
    if (activate != null) {
      activate.accept(target);
    }
    inputPanel.openQuickReactionPicker(target.target(), msgId);
    inputPanel.focusInput();
  }

  @Override
  protected void onUnreactToMessageRequested(String messageId) {
    if (!unreactContextActionVisible()) return;
    String msgId = Objects.toString(messageId, "").trim();
    if (msgId.isEmpty()) return;
    if (activeInputRouter != null) {
      activeInputRouter.activate(inputPanel);
    }
    if (activate != null) {
      activate.accept(target);
    }
    inputPanel.setDraftText("/unreact " + msgId + " ");
    inputPanel.focusInput();
  }

  @Override
  protected void onEditMessageRequested(String messageId) {
    if (!editContextActionVisible()) return;
    String msgId = Objects.toString(messageId, "").trim();
    if (msgId.isEmpty()) return;
    if (activeInputRouter != null) {
      activeInputRouter.activate(inputPanel);
    }
    if (activate != null) {
      activate.accept(target);
    }
    inputPanel.setDraftText("/edit " + msgId + " ");
    inputPanel.focusInput();
  }

  @Override
  protected void onRedactMessageRequested(String messageId) {
    if (!redactContextActionVisible()) return;
    String msgId = Objects.toString(messageId, "").trim();
    if (msgId.isEmpty()) return;
    emitHistoryCommand("/redact " + msgId);
  }

  @Override
  protected boolean revealRedactedMessageContextActionVisible() {
    return transcripts != null;
  }

  @Override
  protected void onRevealRedactedMessageRequested(String messageId) {
    if (target == null || target.isUiOnly()) return;
    ChatRedactedMessageRevealSupport.reveal(
        this, target, messageId, transcripts, redactionAuditService);
  }

  @Override
  protected boolean isOwnMessageForContextActions(String messageId) {
    return transcripts != null && transcripts.isOwnMessage(target, messageId);
  }

  private void emitHistoryCommand(String line) {
    String cmd = Objects.toString(line, "").trim();
    if (cmd.isEmpty()) return;
    if (target == null || target.isStatus() || target.isUiOnly()) return;
    if (activeInputRouter != null) {
      activeInputRouter.activate(inputPanel);
    }
    if (activate != null) {
      activate.accept(target);
    }
    armTailPinOnNextAppendIfAtBottom();
    if (outboundBus != null) {
      outboundBus.emit(cmd);
    }
  }

  @Override
  protected boolean onChannelClicked(String channel) {
    if (channel == null || channel.isBlank()) return false;
    if (activeInputRouter != null) {
      activeInputRouter.activate(inputPanel);
    }
    if (activate != null) {
      activate.accept(target);
    }
    if (outboundBus != null) {
      outboundBus.emit("/join " + channel.trim());
      return true;
    }
    return false;
  }

  @Override
  protected boolean onMessageReferenceClicked(String messageId) {
    int off = transcripts.messageOffsetById(target, messageId);
    if (off >= 0) {
      setFollowTail(false);
      scrollToTranscriptOffset(off);
      return true;
    }

    if (!loadAroundMessageContextActionVisible()) return false;
    String line = buildChatHistoryAroundByMsgIdCommand(messageId);
    if (line.isBlank()) return false;
    emitHistoryCommand(line);
    return true;
  }

  @Override
  protected boolean onManualPreviewRequested(String url, int insertOffset) {
    if (target == null || target.isUiOnly()) return false;
    return transcripts.insertManualPreviewAt(target, insertOffset, url);
  }

  @Override
  public String getPersistentID() {
    return persistentId;
  }

  @Override
  public String getTabText() {
    if (target.isStatus()) return MESSAGES.text("dock.pinnedChat.statusTab");
    return target.target();
  }

  @Override
  protected boolean isFollowTail() {
    return followTail;
  }

  @Override
  protected void setFollowTail(boolean followTail) {
    boolean was = this.followTail;
    this.followTail = followTail;
    if (!was && followTail) {
      maybeSendReadMarker();
    }
  }

  @Override
  protected int getSavedScrollValue() {
    return savedScrollValue;
  }

  @Override
  protected void setSavedScrollValue(int value) {
    this.savedScrollValue = value;
  }

  public TargetRef target() {
    return target;
  }

  public void onShown() {
    SwingUtilities.invokeLater(this::applyReadMarkerViewState);
  }

  @Override
  public void close() {
    try {
      inputPanel.flushTypingDone();
    } catch (Exception ignored) {
    }
    try {
      inputPanel.shutdownResources();
    } catch (Exception ignored) {
    }
    try {
      if (translationSettingsBus != null) {
        translationSettingsBus.removeListener(translationSettingsListener);
      }
    } catch (Exception ignored) {
    }
    try {
      disposables.dispose();
    } catch (Exception ignored) {
    }
    try {
      if (onClosed != null) {
        onClosed.accept(target, inputPanel.getDraftText());
      }
    } catch (Exception ignored) {
    }
    closeDecorators();
    nickContextMenuProvider = null;
  }

  private static String b64(String s) {
    if (s == null) s = "";
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(s.getBytes(StandardCharsets.UTF_8));
  }

  private void showTopicPanel() {
    topicVisible = true;
    topicPanel.setVisible(true);
    topicSplit.setDividerSize(TOPIC_DIVIDER_SIZE);
    int targetHeight = normalizeTopicHeightPx(lastTopicHeightPx);
    topicSplit.setDividerLocation(targetHeight);
    revalidate();
    repaint();
  }

  private void hideTopicPanel() {
    topicVisible = false;
    topicPanel.setVisible(false);
    topicSplit.setDividerSize(0);
    topicSplit.setDividerLocation(0);
    revalidate();
    repaint();
  }

  private static String sanitizeTopic(String topic) {
    if (topic == null) return "";
    return topic.replaceAll("[\\x00-\\x1F\\x7F]", "");
  }

  private static int normalizeTopicHeightPx(int heightPx) {
    return Math.max(MIN_TOPIC_HEIGHT_PX, Math.min(MAX_TOPIC_HEIGHT_PX, heightPx));
  }

  private static final class TopicPanel extends JPanel {
    private final JLabel header = new JLabel();
    private final JTextArea text = new JTextArea();

    private TopicPanel() {
      super(new BorderLayout(8, 6));

      header.setFont(header.getFont().deriveFont(Font.BOLD));

      text.setEditable(false);
      text.setLineWrap(true);
      text.setWrapStyleWord(true);
      text.setOpaque(false);
      // Nimbus paints a framed field behind non-opaque text areas, and reinstalls its padded
      // border over a null one, which clips the topic. Both stay away from explicit values.
      text.setBackground(new Color(0, 0, 0, 0));
      text.setBorder(BorderFactory.createEmptyBorder());

      JPanel top = new JPanel(new BorderLayout());
      top.setOpaque(false);
      top.add(header, BorderLayout.WEST);

      setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
      setOpaque(true);

      add(top, BorderLayout.NORTH);
      add(text, BorderLayout.CENTER);
    }

    void setTopic(String channelName, String topic) {
      String ch = (channelName == null) ? "" : channelName.trim();
      header.setText(
          ch.isEmpty()
              ? MESSAGES.text("chatTopic.header.topic")
              : MESSAGES.text("chatTopic.header.topic.channel", ch, ""));
      text.setText(topic == null ? "" : topic);
      text.setCaretPosition(0);
    }
  }

  private void onLocalTypingStateChanged(String state) {
    if (target == null || target.isStatus() || target.isUiOnly()) return;
    boolean typingAvailable = false;
    try {
      typingAvailable = typingPort.isTypingAvailable(target.serverId());
    } catch (Exception ignored) {
    }
    inputPanel.setTypingSignalAvailable(typingAvailable);
    if (!typingAvailable) {
      String s = normalizeTypingState(state);
      if (!"done".equals(s) && typingUnavailableWarned.compareAndSet(false, true)) {
        String reason =
            Objects.toString(typingPort.typingAvailabilityReason(target.serverId()), "").trim();
        if (reason.isEmpty()) reason = "not negotiated / not allowed";
        log.info(
            "[{}] typing indicators are enabled, but unavailable on this server ({})",
            target.serverId(),
            reason);
      }
      return;
    }
    typingUnavailableWarned.set(false);
    String s = normalizeTypingState(state);
    if (s.isEmpty()) return;
    var unused =
        typingPort
            .sendTyping(target.serverId(), target.target(), s)
            .subscribe(
                () -> inputPanel.onLocalTypingIndicatorSent(s),
                err -> {
                  inputPanel.onLocalTypingIndicatorFailed(s);
                  if (log.isDebugEnabled()) {
                    log.debug(
                        "[{}] typing send failed (target={} state={}): {}",
                        target.serverId(),
                        target.target(),
                        s,
                        err.toString());
                  }
                });
  }

  private static String normalizeTypingState(String state) {
    String s = Objects.toString(state, "").trim().toLowerCase(Locale.ROOT);
    if (s.isEmpty()) return "";
    return switch (s) {
      case "active", "composing" -> "active";
      case "paused" -> "paused";
      case "done", "inactive" -> "done";
      default -> "";
    };
  }

  private boolean isLoadNewerHistorySupportedForServer(String serverId) {
    return messageActionCapabilityPolicy.canLoadNewerHistory(serverId);
  }

  private boolean isChatHistorySupportedForServer(String serverId) {
    return messageActionCapabilityPolicy.canLoadAroundMessage(serverId);
  }

  private boolean isMessageEditSupportedForServer(String serverId) {
    return messageActionCapabilityPolicy.canEdit(serverId);
  }

  private boolean isMessageRedactionSupportedForServer(String serverId) {
    return messageActionCapabilityPolicy.canRedact(serverId);
  }

  private void applyReadMarkerViewState() {
    int unreadJumpOffset = transcripts.readMarkerJumpOffset(target);
    if (unreadJumpOffset >= 0) {
      setFollowTail(false);
      scrollToTranscriptOffset(unreadJumpOffset);
      updateScrollStateFromBar();
      return;
    }

    if (isTranscriptAtBottom()) {
      maybeSendReadMarker();
    }
  }

  private void maybeSendReadMarker() {
    if (target == null || target.isStatus() || target.isUiOnly()) return;
    if (!readMarkerFeatureSupport.isAvailable(target.serverId())) return;

    long now = System.currentTimeMillis();
    if ((now - lastReadMarkerSentAtMs) < READ_MARKER_SEND_COOLDOWN_MS) return;
    lastReadMarkerSentAtMs = now;

    transcripts.updateReadMarker(target, now);
    var unused =
        readMarkerFeatureSupport
            .send(target.serverId(), target.target(), Instant.ofEpochMilli(now))
            .subscribe(() -> {}, err -> {});
  }
}

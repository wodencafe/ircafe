package cafe.woden.ircclient.ui.coordinator;

import cafe.woden.ircclient.app.api.DraftTranslationPort;
import cafe.woden.ircclient.app.api.MessageTranslationRequestPort;
import cafe.woden.ircclient.app.api.MessageTranslationSettingsPort;
import cafe.woden.ircclient.app.translation.MessageTranslationLanguageCatalogSupport;
import cafe.woden.ircclient.app.translation.spi.MessageTranslationLanguage;
import cafe.woden.ircclient.app.translation.spi.MessageTranslationResult;
import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.config.api.InstalledPluginsPort;
import cafe.woden.ircclient.model.TargetRef;
import cafe.woden.ircclient.ui.chat.transcript.message.MessageTranslationSource;
import cafe.woden.ircclient.ui.input.MessageInputPanel;
import cafe.woden.ircclient.ui.input.OutboundMessageTranslationDialog;
import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.util.ChatTranscriptContextMenuDecorator;
import java.awt.Component;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletionStage;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Connects a chat view's transcript and input bar to message translation.
 *
 * <p>The translation ports may be null, in which case the matching action is unavailable.
 */
public final class ChatTranslationCoordinator {

  private static final Logger log = LoggerFactory.getLogger(ChatTranslationCoordinator.class);

  @FunctionalInterface
  interface DraftDialog {
    void show(
        Component owner,
        String draft,
        List<MessageTranslationLanguage> targetLanguages,
        String initialTargetLanguage,
        Function<String, CompletionStage<MessageTranslationResult>> translator,
        Consumer<String> onAccepted);
  }

  @FunctionalInterface
  interface Notice {
    void show(Component owner, String messageKey, int messageType);
  }

  private final String viewName;
  private final Component owner;
  private final Supplier<TargetRef> targetSupplier;
  private final BiFunction<TargetRef, String, MessageTranslationSource> sourceLookup;
  private final MessageInputPanel inputPanel;
  private final Consumer<TargetRef> beforeDraftTranslation;
  private final MessageTranslationRequestPort requests;
  private final MessageTranslationSettingsPort settingsPort;
  private final DraftTranslationPort drafts;
  private final InstalledPluginsPort installedPlugins;
  private final DraftDialog draftDialog;
  private final Notice notice;
  private final Consumer<IrcProperties.Client.Translation> settingsListener =
      settings -> SwingUtilities.invokeLater(this::refreshDraftActionVisibility);

  /**
   * @param viewName identifies the chat view in log messages
   * @param beforeDraftTranslation runs just before the draft translation dialog opens
   */
  public ChatTranslationCoordinator(
      String viewName,
      Component owner,
      Supplier<TargetRef> targetSupplier,
      BiFunction<TargetRef, String, MessageTranslationSource> sourceLookup,
      MessageInputPanel inputPanel,
      Consumer<TargetRef> beforeDraftTranslation,
      MessageTranslationRequestPort requests,
      MessageTranslationSettingsPort settingsPort,
      DraftTranslationPort drafts,
      InstalledPluginsPort installedPlugins) {
    this(
        viewName,
        owner,
        targetSupplier,
        sourceLookup,
        inputPanel,
        beforeDraftTranslation,
        requests,
        settingsPort,
        drafts,
        installedPlugins,
        OutboundMessageTranslationDialog::showDialog,
        ChatTranslationCoordinator::showNotice);
  }

  ChatTranslationCoordinator(
      String viewName,
      Component owner,
      Supplier<TargetRef> targetSupplier,
      BiFunction<TargetRef, String, MessageTranslationSource> sourceLookup,
      MessageInputPanel inputPanel,
      Consumer<TargetRef> beforeDraftTranslation,
      MessageTranslationRequestPort requests,
      MessageTranslationSettingsPort settingsPort,
      DraftTranslationPort drafts,
      InstalledPluginsPort installedPlugins,
      DraftDialog draftDialog,
      Notice notice) {
    this.viewName = Objects.requireNonNull(viewName, "viewName");
    this.owner = Objects.requireNonNull(owner, "owner");
    this.targetSupplier = Objects.requireNonNull(targetSupplier, "targetSupplier");
    this.sourceLookup = Objects.requireNonNull(sourceLookup, "sourceLookup");
    this.inputPanel = Objects.requireNonNull(inputPanel, "inputPanel");
    this.beforeDraftTranslation =
        Objects.requireNonNull(beforeDraftTranslation, "beforeDraftTranslation");
    this.requests = requests;
    this.settingsPort = settingsPort;
    this.drafts = drafts;
    this.installedPlugins = Objects.requireNonNull(installedPlugins, "installedPlugins");
    this.draftDialog = Objects.requireNonNull(draftDialog, "draftDialog");
    this.notice = Objects.requireNonNull(notice, "notice");
  }

  /**
   * Connects the input bar's translate action and follows settings changes until {@link #close}.
   */
  public void bind() {
    inputPanel.setOnOutboundTranslationRequested(this::requestDraftTranslation);
    if (settingsPort != null) {
      settingsPort.addListener(settingsListener);
    }
    refreshDraftActionVisibility();
  }

  public void close() {
    if (settingsPort != null) {
      settingsPort.removeListener(settingsListener);
    }
  }

  public void refreshDraftActionVisibility() {
    inputPanel.setOutboundTranslationActionVisible(draftTranslationAvailable(settings()));
  }

  public boolean messageActionVisible() {
    return isChatTarget(targetSupplier.get());
  }

  public boolean messageActionEnabled() {
    IrcProperties.Client.Translation settings = settings();
    return settings != null && settings.enabled() && requests != null && messageActionVisible();
  }

  public List<ChatTranscriptContextMenuDecorator.TranslationLanguageChoice> languageChoices() {
    return targetLanguages(settings()).stream()
        .map(
            language ->
                new ChatTranscriptContextMenuDecorator.TranslationLanguageChoice(
                    language.code(), language.label() + " (" + language.code() + ")"))
        .toList();
  }

  public void requestMessageTranslation(String messageId, String targetLanguage) {
    if (requests == null) {
      log.warn(
          "[translation] manual request from {} ignored because dispatcher is unavailable",
          viewName);
      return;
    }
    TargetRef target = targetSupplier.get();
    if (!isChatTarget(target)) {
      log.warn(
          "[translation] manual request from {} ignored because target is unavailable", viewName);
      return;
    }
    String msgId = Objects.toString(messageId, "").trim();
    String language = Objects.toString(targetLanguage, "").trim();
    if (msgId.isBlank() || language.isBlank()) {
      log.warn(
          "[translation] manual request from {} ignored because msgid or target language is blank",
          viewName);
      return;
    }

    MessageTranslationSource source = sourceLookup.apply(target, msgId);
    if (source == null || Objects.toString(source.text(), "").isBlank()) {
      log.warn(
          "[translation] manual request from {} ignored because transcript source is missing target={} msgid={}",
          viewName,
          target,
          msgId);
      return;
    }
    Instant at =
        source.epochMs() == null || source.epochMs() <= 0
            ? Instant.now()
            : Instant.ofEpochMilli(source.epochMs());
    boolean scheduled =
        requests.requestManualMessageTranslation(
            target, at, source.fromNick(), msgId, source.text(), language);
    if (!scheduled) {
      log.warn(
          "[translation] manual request from {} was not scheduled target={} msgid={} targetLanguage={}",
          viewName,
          target,
          msgId,
          language);
    }
  }

  private void requestDraftTranslation() {
    IrcProperties.Client.Translation settings = settings();
    if (!draftTranslationAvailable(settings)) {
      refreshDraftActionVisibility();
      return;
    }
    TargetRef target = targetSupplier.get();
    if (!isChatTarget(target)) {
      notice.show(
          owner, "chatDock.outboundTranslation.noTarget.message", JOptionPane.WARNING_MESSAGE);
      return;
    }
    String draft = inputPanel.getDraftText();
    if (Objects.toString(draft, "").isBlank()) {
      notice.show(
          owner,
          "chatDock.outboundTranslation.emptyDraft.message",
          JOptionPane.INFORMATION_MESSAGE);
      return;
    }
    beforeDraftTranslation.accept(target);

    draftDialog.show(
        owner,
        draft,
        targetLanguages(settings),
        settings.targetLanguage(),
        language -> drafts.translateDraft(target, draft, language),
        translated -> {
          inputPanel.setDraftText(translated);
          inputPanel.focusInput();
        });
  }

  private IrcProperties.Client.Translation settings() {
    return settingsPort == null ? null : settingsPort.get();
  }

  private boolean draftTranslationAvailable(IrcProperties.Client.Translation settings) {
    return settings != null && settings.enabled() && drafts != null;
  }

  private List<MessageTranslationLanguage> targetLanguages(
      IrcProperties.Client.Translation settings) {
    return MessageTranslationLanguageCatalogSupport.availableTargets(settings, installedPlugins);
  }

  private static boolean isChatTarget(TargetRef target) {
    return target != null && !target.isUiOnly();
  }

  private static void showNotice(Component owner, String messageKey, int messageType) {
    UiMessages messages = UiMessages.bundledDefaults();
    JOptionPane.showMessageDialog(
        owner,
        messages.text(messageKey),
        messages.text("chatDock.outboundTranslation.title"),
        messageType);
  }
}

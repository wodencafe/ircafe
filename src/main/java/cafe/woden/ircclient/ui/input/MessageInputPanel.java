package cafe.woden.ircclient.ui.input;

import cafe.woden.ircclient.app.commands.SlashCommandAutocompletePort;
import cafe.woden.ircclient.config.api.InstalledPluginsPort;
import cafe.woden.ircclient.irc.ircv3.Ircv3ReactionDraftPolicy;
import cafe.woden.ircclient.irc.ircv3.Ircv3ReplyDraftPolicy;
import cafe.woden.ircclient.ui.backend.BackendUiProfile;
import cafe.woden.ircclient.ui.icons.SvgIcons;
import cafe.woden.ircclient.ui.input.spi.MatrixUploadMsgTypeProvider;
import cafe.woden.ircclient.ui.input.spi.MessageInputSpellcheckDictionaryProvider;
import cafe.woden.ircclient.ui.input.spi.MessageInputWordSuggestionProvider;
import cafe.woden.ircclient.ui.localization.UiMessages;
import cafe.woden.ircclient.ui.settings.UiSettings;
import cafe.woden.ircclient.ui.settings.UiSettingsBus;
import cafe.woden.ircclient.ui.settings.spellcheck.SpellcheckSettings;
import cafe.woden.ircclient.ui.settings.spellcheck.SpellcheckSettingsBus;
import cafe.woden.ircclient.ui.text.SingleLineEmojiTextPane;
import cafe.woden.ircclient.ui.util.EmojiFontSupport;
import cafe.woden.ircclient.ui.util.EmojiTextSupport;
import cafe.woden.ircclient.ui.util.UiColorKeys;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.processors.FlowableProcessor;
import io.reactivex.rxjava3.processors.PublishProcessor;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.ActionMap;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.InputMap;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.OverlayLayout;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import javax.swing.UIManager;
import javax.swing.text.BadLocationException;
import javax.swing.text.Element;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class MessageInputPanel extends JPanel {
  private static final Logger log = LoggerFactory.getLogger(MessageInputPanel.class);
  private static final UiMessages MESSAGES = UiMessages.bundledDefaults();
  public static final String ID = "input";
  private final SingleLineEmojiTextPane input = new SingleLineEmojiTextPane();
  private final JScrollPane inputScroll = new JScrollPane(input);
  private final JButton attach = new JButton();
  private final JButton translate = new JButton();
  private final JButton send = new JButton();

  private final JPanel typingBanner = new JPanel(new BorderLayout());
  private final JLabel typingBannerLabel = new JLabel();
  private final TypingDotsIndicator typingDotsIndicator = new TypingDotsIndicator();
  private final TypingSignalIndicator typingSignalIndicator = new TypingSignalIndicator();
  private final MessageInputUndoSupport undoSupport;
  private final MessageInputSpellcheckSupport spellcheckSupport;
  private final MessageInputSpellcheckHoverPopupSupport spellcheckHoverPopupSupport;
  private final MessageInputNickCompletionSupport nickCompletionSupport;
  private final MessageInputHintPopupSupport hintPopupSupport;
  private final MessageInputContextMenuSupport contextMenuSupport;
  private final MessageInputComposeSupport composeSupport;
  private final MessageInputUploadUxMode ircUploadUxMode = new IrcMessageInputUploadUxMode();
  private final MessageInputUploadUxMode matrixUploadUxMode;
  private final MessageInputUploadUxMode.Context uploadUxContext =
      new MessageInputUploadUxContext();
  private boolean programmaticEdit;
  private final FlowableProcessor<String> outbound =
      PublishProcessor.<String>create().toSerialized();
  private volatile Runnable onActivated = () -> {};
  private volatile Runnable onOutboundTranslationRequested = () -> {};
  private volatile Consumer<String> onDraftChanged = t -> {};
  private volatile BackendUiProfile backendUiProfile = BackendUiProfile.ircOnly("");
  private final MessageInputTypingSupport typingSupport;
  private final UiSettingsBus settingsBus;
  private final SpellcheckSettingsBus spellcheckSettingsBus;
  private final MessageInputHistorySupport historySupport;
  private final Consumer<UiSettings> settingsListener = this::applySettings;
  private final Consumer<SpellcheckSettings> spellcheckSettingsListener = this::onSpellcheckChanged;
  private boolean shutdown;
  private boolean inputEmojiRestyleQueued;
  private boolean outboundTranslationActionVisible;

  public MessageInputPanel(UiSettingsBus settingsBus, CommandHistoryStore historyStore) {
    this(settingsBus, historyStore, null, null);
  }

  public MessageInputPanel(
      UiSettingsBus settingsBus,
      CommandHistoryStore historyStore,
      SpellcheckSettingsBus spellcheckSettingsBus) {
    this(settingsBus, historyStore, spellcheckSettingsBus, null);
  }

  public MessageInputPanel(
      UiSettingsBus settingsBus,
      CommandHistoryStore historyStore,
      SpellcheckSettingsBus spellcheckSettingsBus,
      SlashCommandAutocompletePort slashCommandPresentationCatalog) {
    this(settingsBus, historyStore, spellcheckSettingsBus, slashCommandPresentationCatalog, null);
  }

  public MessageInputPanel(
      UiSettingsBus settingsBus,
      CommandHistoryStore historyStore,
      SpellcheckSettingsBus spellcheckSettingsBus,
      SlashCommandAutocompletePort slashCommandPresentationCatalog,
      InstalledPluginsPort installedPlugins) {
    super(new BorderLayout(0, 0));
    this.settingsBus = settingsBus;
    this.spellcheckSettingsBus = spellcheckSettingsBus;
    List<MatrixUploadMsgTypeProvider> matrixUploadMsgTypeProviders =
        MessageInputPluginProviders.matrixUploadMsgTypeProviders(installedPlugins);
    this.matrixUploadUxMode = new MatrixMessageInputUploadUxMode(matrixUploadMsgTypeProviders);

    this.undoSupport = new MessageInputUndoSupport(input, () -> programmaticEdit);
    SpellcheckSettings spellcheck =
        spellcheckSettingsBus != null ? spellcheckSettingsBus.get() : SpellcheckSettings.defaults();
    List<MessageInputSpellcheckDictionaryProvider> spellcheckDictionaryProviders =
        MessageInputPluginProviders.spellcheckDictionaryProviders(installedPlugins);
    this.spellcheckSupport =
        new MessageInputSpellcheckSupport(input, spellcheck, spellcheckDictionaryProviders);
    this.spellcheckHoverPopupSupport =
        new MessageInputSpellcheckHoverPopupSupport(this, input, spellcheckSupport, spellcheck);
    MessageInputWordSuggestionProvider wordSuggestionProvider =
        MessageInputPluginProviders.wordSuggestionProvider(spellcheckSupport, installedPlugins);
    this.nickCompletionSupport =
        new MessageInputNickCompletionSupport(
            this,
            input,
            this.undoSupport,
            wordSuggestionProvider,
            slashCommandPresentationCatalog != null
                ? slashCommandPresentationCatalog.autocompleteCommands()
                : List.of());
    this.hintPopupSupport =
        new MessageInputHintPopupSupport(this, input, nickCompletionSupport::firstCompletionHint);

    MessageInputUiHooks hooks =
        new MessageInputUiHooks() {
          @Override
          public void updateHint() {
            hintPopupSupport.updateHint();
          }

          @Override
          public void markCompletionUiDirty() {
            nickCompletionSupport.markUiDirty();
          }

          @Override
          public void runProgrammaticEdit(Runnable r) {
            MessageInputPanel.this.runProgrammaticEdit(r);
          }

          @Override
          public void focusInput() {
            MessageInputPanel.this.focusInput();
          }

          @Override
          public void flushTypingDone() {
            MessageInputPanel.this.flushTypingDone();
          }

          @Override
          public void fireDraftChanged() {
            MessageInputPanel.this.fireDraftChanged();
          }

          @Override
          public void sendOutbound(String line) {
            if (line == null || line.isBlank()) return;
            outbound.onNext(line);
          }
        };

    this.typingSupport =
        new MessageInputTypingSupport(
            input,
            typingBanner,
            typingBannerLabel,
            typingDotsIndicator,
            typingSignalIndicator,
            settingsBus::get,
            hooks);
    this.historySupport =
        new MessageInputHistorySupport(
            input, historyStore, nickCompletionSupport.getAutoCompletion(), undoSupport, hooks);

    this.contextMenuSupport =
        new MessageInputContextMenuSupport(input, undoSupport, historySupport, spellcheckSupport);

    this.composeSupport = new MessageInputComposeSupport(this, this, input, send, hooks);

    buildLayout();
    installSupports();
    installInputSurface();
    installDraftListeners();
    installSendActions();
    installUploadActions();
    installActivationListeners();
    installEscapeHandler();

    UiSettings initial = settingsBus.get();
    applySettings(initial);
    refreshUploadUxState();
  }

  private void buildLayout() {
    configureTypingBanner();
    configureInputShell();
    configureTypingSignalIndicator();

    JPanel sendOverlay = new JPanel();
    sendOverlay.setOpaque(false);
    sendOverlay.setLayout(new OverlayLayout(sendOverlay));
    sendOverlay.add(send);
    sendOverlay.add(typingSignalIndicator);

    JPanel actionRow = new JPanel();
    actionRow.setOpaque(false);
    actionRow.setLayout(new BoxLayout(actionRow, BoxLayout.X_AXIS));
    actionRow.add(attach);
    actionRow.add(translate);
    actionRow.add(sendOverlay);

    JPanel inputRow = new JPanel(new BorderLayout(0, 0));
    inputRow.setOpaque(false);
    inputRow.add(inputScroll, BorderLayout.CENTER);
    inputRow.add(actionRow, BorderLayout.EAST);

    JPanel center = new JPanel(new BorderLayout(0, 2));
    center.setOpaque(false);

    JPanel bannerStack = new JPanel();
    bannerStack.setOpaque(false);
    bannerStack.setLayout(new BoxLayout(bannerStack, BoxLayout.Y_AXIS));
    bannerStack.add(composeSupport.banner());
    bannerStack.add(typingBanner);

    center.add(bannerStack, BorderLayout.NORTH);
    center.add(inputRow, BorderLayout.CENTER);

    JPanel shell = new JPanel(new BorderLayout(0, 0));
    shell.setOpaque(true);
    Color textBg = UIManager.getColor(UiColorKeys.TEXT_FIELD_BACKGROUND);
    if (textBg == null) textBg = input.getBackground();
    if (textBg != null) {
      shell.setBackground(textBg);
      input.setBackground(textBg);
    }
    clearInputCharacterBackground();
    shell.setBorder(
        BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(resolveInputShellBorderColor(), 1, true),
            BorderFactory.createEmptyBorder(2, 6, 2, 2)));
    shell.add(center, BorderLayout.CENTER);

    add(shell, BorderLayout.CENTER);
  }

  private void configureTypingBanner() {
    typingBanner.setOpaque(false);
    typingBanner.setBorder(BorderFactory.createEmptyBorder(0, 0, 2, 0));
    typingBannerLabel.setText("");
    // FlatLaf will render this a bit subtler if available; otherwise it's a normal label.
    typingBannerLabel.putClientProperty("FlatLaf.styleClass", "small");
    typingDotsIndicator.setVisible(false);
    typingDotsIndicator.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 0));
    typingBanner.add(typingBannerLabel, BorderLayout.CENTER);
    typingBanner.add(typingDotsIndicator, BorderLayout.EAST);
    typingBanner.setVisible(false);
  }

  private void configureInputShell() {
    input.setOpaque(false);
    clearInputCharacterBackground();
    input.setBorder(BorderFactory.createEmptyBorder(5, 6, 5, 6));
    inputScroll.setBorder(null);
    inputScroll.setOpaque(false);
    inputScroll.getViewport().setOpaque(false);
    inputScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    inputScroll.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER);
    applyInputSurfaceCursor();

    attach.setName("messageAttachButton");
    attach.setText("+");
    attach.setToolTipText(MESSAGES.text("messageInput.attach.tooltip"));
    if (attach.getAccessibleContext() != null) {
      attach.getAccessibleContext().setAccessibleName(MESSAGES.text("messageInput.attach.name"));
      attach
          .getAccessibleContext()
          .setAccessibleDescription(MESSAGES.text("messageInput.attach.description"));
    }
    attach.setOpaque(false);
    attach.setContentAreaFilled(false);
    attach.setFocusPainted(false);
    attach.setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
    attach.setPreferredSize(new Dimension(34, 30));

    translate.setName("messageTranslateButton");
    translate.setText("");
    translate.setIcon(SvgIcons.action("translate", 16));
    translate.setDisabledIcon(SvgIcons.actionDisabled("translate", 16));
    translate.setToolTipText(MESSAGES.text("messageInput.translate.tooltip"));
    if (translate.getAccessibleContext() != null) {
      translate
          .getAccessibleContext()
          .setAccessibleName(MESSAGES.text("messageInput.translate.name"));
      translate
          .getAccessibleContext()
          .setAccessibleDescription(MESSAGES.text("messageInput.translate.description"));
    }
    translate.setOpaque(false);
    translate.setContentAreaFilled(false);
    translate.setFocusPainted(false);
    translate.setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
    translate.setPreferredSize(new Dimension(34, 30));
    translate.setVisible(false);

    send.setName("messageSendButton");
    send.setText("");
    // Arrow visuals are painted by TypingSignalIndicator so all states share one icon design.
    send.setIcon(null);
    send.setDisabledIcon(null);
    send.setToolTipText(MESSAGES.text("messageInput.send.tooltip.message"));
    if (send.getAccessibleContext() != null) {
      send.getAccessibleContext()
          .setAccessibleName(MESSAGES.text("messageInput.send.tooltip.message"));
      send.getAccessibleContext()
          .setAccessibleDescription(MESSAGES.text("messageInput.send.description"));
    }
    send.setOpaque(false);
    send.setContentAreaFilled(false);
    send.setFocusPainted(false);
    // Avoid divider paint artifacts from overlapping borders in some themes.
    send.setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
    send.setPreferredSize(new Dimension(38, 30));
  }

  private void configureTypingSignalIndicator() {
    typingSignalIndicator.setVisible(true);
    typingSignalIndicator.setAlignmentX(0.5f);
    typingSignalIndicator.setAlignmentY(0.5f);
    typingSignalIndicator.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 0));
    send.setAlignmentX(0.5f);
    send.setAlignmentY(0.5f);
  }

  private static Color resolveInputShellBorderColor() {
    Color c = UIManager.getColor(UiColorKeys.COMPONENT_BORDER_COLOR);
    if (c == null) c = UIManager.getColor(UiColorKeys.TEXT_FIELD_BORDER_COLOR);
    if (c == null) c = UIManager.getColor(UiColorKeys.SEPARATOR_FOREGROUND);
    if (c == null) c = new Color(0x8B8F95);
    return c;
  }

  private void installSupports() {
    hintPopupSupport.installListeners();
    spellcheckHoverPopupSupport.installListeners();

    undoSupport.installKeybindings();
    nickCompletionSupport.install();
    installHistoryKeybindings();
  }

  private void installInputSurface() {
    contextMenuSupport.install();
    input.setFocusTraversalKeysEnabled(false);

    input.addCaretListener(e -> hintPopupSupport.updateHint());
  }

  private void applyInputSurfaceCursor() {
    Cursor cursor =
        isInputEditable()
            ? Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR)
            : Cursor.getDefaultCursor();
    input.setCursor(cursor);
    inputScroll.setCursor(cursor);
    inputScroll.getViewport().setCursor(cursor);
  }

  private void installDraftListeners() {
    input
        .getDocument()
        .addDocumentListener(
            new javax.swing.event.DocumentListener() {
              @Override
              public void insertUpdate(javax.swing.event.DocumentEvent e) {
                onDraftDocumentChanged();
              }

              @Override
              public void removeUpdate(javax.swing.event.DocumentEvent e) {
                onDraftDocumentChanged();
              }

              @Override
              public void changedUpdate(javax.swing.event.DocumentEvent e) {}
            });

    input.getDocument().addUndoableEditListener(e -> undoSupport.handleUndoableEdit(e.getEdit()));
  }

  private void installSendActions() {
    ActionMap am = input.getActionMap();
    InputMap im = input.getInputMap(JComponent.WHEN_FOCUSED);
    am.put(
        "ircafe.emit",
        new AbstractAction() {
          @Override
          public void actionPerformed(ActionEvent e) {
            emit();
          }
        });
    im.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "ircafe.emit");
    translate.addActionListener(e -> runOutboundTranslationRequested());
    send.addActionListener(e -> emit());
  }

  private void installUploadActions() {
    attach.addActionListener(e -> runAttachRequested());
    UploadTransferHandler sharedDropHandler = new UploadTransferHandler(null);
    setTransferHandler(sharedDropHandler);
    attach.setTransferHandler(sharedDropHandler);
    translate.setTransferHandler(sharedDropHandler);
    send.setTransferHandler(sharedDropHandler);
    TransferHandler defaultInputTransferHandler = input.getTransferHandler();
    input.setTransferHandler(new UploadTransferHandler(defaultInputTransferHandler));
  }

  private void runAttachRequested() {
    uploadUxModeForActiveServer().runAttachAction(uploadUxContext);
  }

  private void installActivationListeners() {
    // Mark this input surface as "active" when the user interacts with it.
    FocusAdapter focusAdapter =
        new FocusAdapter() {
          @Override
          public void focusGained(FocusEvent e) {
            fireActivated();
            hintPopupSupport.updateHint();
            nickCompletionSupport.markUiDirty();
          }

          @Override
          public void focusLost(FocusEvent e) {
            undoSupport.endCompoundEdit();
            // Moving to Send is part of composing, not abandoning the draft.
            Component opposite = e.getOppositeComponent();
            if (opposite == null
                || !SwingUtilities.isDescendingFrom(opposite, MessageInputPanel.this)) {
              flushTypingForBufferSwitch();
            }
            hintPopupSupport.updateHint();
            nickCompletionSupport.markUiDirty();
          }
        };
    input.addFocusListener(focusAdapter);
    attach.addFocusListener(focusAdapter);
    translate.addFocusListener(focusAdapter);
    send.addFocusListener(focusAdapter);

    MouseAdapter activationMouseAdapter =
        new MouseAdapter() {
          @Override
          public void mousePressed(MouseEvent e) {
            undoSupport.endCompoundEdit();
            fireActivated();
          }
        };
    input.addMouseListener(activationMouseAdapter);
    attach.addMouseListener(activationMouseAdapter);
    translate.addMouseListener(activationMouseAdapter);
    send.addMouseListener(activationMouseAdapter);
    addMouseListener(activationMouseAdapter);

    MouseAdapter inputSurfaceMouseAdapter =
        new MouseAdapter() {
          @Override
          public void mousePressed(MouseEvent e) {
            if (e.isPopupTrigger()) {
              return;
            }
            undoSupport.endCompoundEdit();
            fireActivated();
            focusInput();
          }
        };
    inputScroll.addMouseListener(inputSurfaceMouseAdapter);
    inputScroll.getViewport().addMouseListener(inputSurfaceMouseAdapter);
  }

  private void installEscapeHandler() {
    // Swing key bindings (InputMap/ActionMap) instead of a KeyListener:
    //  - end the current undo group when the user navigates the caret (left/right/home/end)
    //  - ESC cancels history-browse mode (but otherwise falls through to other handlers like
    // AutoCompletion)
    ActionMap am = input.getActionMap();
    InputMap im = input.getInputMap(JComponent.WHEN_FOCUSED);

    am.put(
        "ircafe.endUndoGroup",
        new AbstractAction() {
          @Override
          public void actionPerformed(ActionEvent e) {
            undoSupport.endCompoundEdit();
          }
        });

    // Bind on KEY RELEASE so we don't steal the normal caret-navigation actions from the text
    // field.
    int[] navKeys = {KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT, KeyEvent.VK_HOME, KeyEvent.VK_END};
    int[] mods = {
      0,
      java.awt.event.InputEvent.SHIFT_DOWN_MASK,
      java.awt.event.InputEvent.CTRL_DOWN_MASK,
      java.awt.event.InputEvent.CTRL_DOWN_MASK | java.awt.event.InputEvent.SHIFT_DOWN_MASK,
      java.awt.event.InputEvent.ALT_DOWN_MASK,
      java.awt.event.InputEvent.ALT_DOWN_MASK | java.awt.event.InputEvent.SHIFT_DOWN_MASK
    };
    for (int key : navKeys) {
      for (int mod : mods) {
        im.put(KeyStroke.getKeyStroke(key, mod, true), "ircafe.endUndoGroup");
      }
    }

    am.put(
        "ircafe.cancelHistoryBrowse",
        new AbstractAction() {
          @Override
          public void actionPerformed(ActionEvent e) {
            if (!historySupport.isBrowsing()) return;
            historySupport.exitBrowse(true);
          }
        });
    // Also bind on release so other ESC handlers (e.g. completion popup dismissal) still run when
    // not browsing.
    im.put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0, true), "ircafe.cancelHistoryBrowse");
  }

  private void runProgrammaticEdit(Runnable r) {
    boolean prev = programmaticEdit;
    programmaticEdit = true;
    try {
      r.run();
    } finally {
      programmaticEdit = prev;
    }
  }

  private void installHistoryKeybindings() {
    historySupport.installKeybindings();

    // WeeChat-style filter toggles:
    //  - Alt+= toggles global filtering (/filter toggle)
    //  - Alt+- toggles filtering for current buffer (/filter toggle @)
    ActionMap am = input.getActionMap();
    InputMap im = input.getInputMap(JComponent.WHEN_FOCUSED);
    am.put(
        "ircafe.filterToggleGlobal",
        new AbstractAction() {
          @Override
          public void actionPerformed(ActionEvent e) {
            outbound.onNext("/filter toggle");
          }
        });
    am.put(
        "ircafe.filterToggleBuffer",
        new AbstractAction() {
          @Override
          public void actionPerformed(ActionEvent e) {
            outbound.onNext("/filter toggle @");
          }
        });

    // On US keyboards, the "+=" key is VK_EQUALS (with Shift producing '+').
    im.put(
        KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, KeyEvent.ALT_DOWN_MASK),
        "ircafe.filterToggleGlobal");
    im.put(
        KeyStroke.getKeyStroke(
            KeyEvent.VK_EQUALS, KeyEvent.ALT_DOWN_MASK | KeyEvent.SHIFT_DOWN_MASK),
        "ircafe.filterToggleGlobal");
    im.put(
        KeyStroke.getKeyStroke(KeyEvent.VK_MINUS, KeyEvent.ALT_DOWN_MASK),
        "ircafe.filterToggleBuffer");
  }

  @Override
  public void addNotify() {
    super.addNotify();
    if (settingsBus != null) settingsBus.addListener(settingsListener);
    if (spellcheckSettingsBus != null)
      spellcheckSettingsBus.addListener(spellcheckSettingsListener);
    hintPopupSupport.updateHint();
    nickCompletionSupport.onAddNotify();
    spellcheckSupport.onDraftChanged();
  }

  @Override
  public void removeNotify() {
    spellcheckHoverPopupSupport.onDraftChanged();
    hintPopupSupport.hide();
    typingSupport.onRemoveNotify();
    spellcheckSupport.onRemoveNotify();
    if (spellcheckSettingsBus != null)
      spellcheckSettingsBus.removeListener(spellcheckSettingsListener);
    if (settingsBus != null) settingsBus.removeListener(settingsListener);
    super.removeNotify();
  }

  public void shutdownResources() {
    if (shutdown) return;
    shutdown = true;
    if (!SwingUtilities.isEventDispatchThread()) {
      SwingUtilities.invokeLater(this::shutdownResourcesOnEdt);
      return;
    }
    shutdownResourcesOnEdt();
  }

  private void shutdownResourcesOnEdt() {
    spellcheckHoverPopupSupport.shutdown();
    hintPopupSupport.shutdown();
    nickCompletionSupport.shutdown();
    spellcheckSupport.shutdown();
    typingSupport.onRemoveNotify();
    if (spellcheckSettingsBus != null)
      spellcheckSettingsBus.removeListener(spellcheckSettingsListener);
    if (settingsBus != null) settingsBus.removeListener(settingsListener);
  }

  private void onSpellcheckChanged(SpellcheckSettings settings) {
    spellcheckHoverPopupSupport.onSettingsApplied(settings);
    spellcheckSupport.onSettingsApplied(settings);
    hintPopupSupport.updateHint();
    nickCompletionSupport.markUiDirty();
  }

  private void applySettings(UiSettings s) {
    if (s == null) return;
    try {
      Font preferred = new Font(s.chatFontFamily(), Font.PLAIN, s.chatFontSize());
      Font inputFont = EmojiFontSupport.resolveMessageInputFont(preferred);
      input.setFont(inputFont);
      attach.setFont(preferred);
      translate.setFont(preferred);
      send.setFont(preferred);
      typingBannerLabel.setFont(inputFont.deriveFont(Math.max(10f, inputFont.getSize2D() - 2f)));
      typingDotsIndicator.setFont(typingBannerLabel.getFont());
      typingSignalIndicator.setFont(typingBannerLabel.getFont());
      hintPopupSupport.onAppearanceChanged(inputFont);
      spellcheckHoverPopupSupport.onAppearanceChanged(inputFont);
      runProgrammaticEdit(this::clearInputCharacterBackground);

      // Mark completion popup UI dirty when appearance changes (e.g., accent sliders).
      // Refresh existing popup windows if present.
      applyNickCompletionPreferences();
      nickCompletionSupport.markUiDirtyAndRefreshAsync();
    } catch (Exception ex) {
      log.warn("[MessageInputPanel] applySettings failed", ex);
    }

    queueInputEmojiRestyle();
    typingSupport.onSettingsApplied(s);
  }

  private void applyNickCompletionPreferences() {
    boolean cycleWithTab = settingsBus != null && settingsBus.nickCompletionCycleWithTabEnabled();
    boolean appendAddressSuffix =
        settingsBus == null || settingsBus.nickCompletionAppendAddressSuffixEnabled();
    nickCompletionSupport.setCompletionPreferences(cycleWithTab, appendAddressSuffix);
  }

  public void setNickCompletions(List<String> nicks) {
    spellcheckSupport.setNickWhitelist(nicks);
    nickCompletionSupport.setNickCompletions(nicks);
    hintPopupSupport.updateHint();
  }

  private void onDraftDocumentChanged() {
    queueInputEmojiRestyle();
    hintPopupSupport.updateHint();
    nickCompletionSupport.markUiDirty();
    spellcheckHoverPopupSupport.onDraftChanged();
    spellcheckSupport.onDraftChanged();
    fireDraftChanged();
    historySupport.onUserEdit(programmaticEdit);
    if (!programmaticEdit) {
      typingSupport.onUserEdit(programmaticEdit);
    }
  }

  private void queueInputEmojiRestyle() {
    if (inputEmojiRestyleQueued) {
      return;
    }
    if (!(input.getDocument() instanceof StyledDocument doc)) {
      return;
    }
    inputEmojiRestyleQueued = true;
    SwingUtilities.invokeLater(
        () -> {
          inputEmojiRestyleQueued = false;
          runProgrammaticEdit(() -> applyInputEmojiStyles(doc));
        });
  }

  private void applyInputEmojiStyles(StyledDocument doc) {
    try {
      int len = doc.getLength();
      if (len <= 0) {
        return;
      }

      String text = doc.getText(0, len);
      clearInputDefaultCharacterBackground();
      doc.setCharacterAttributes(0, len, new SimpleAttributeSet(), true);

      int offset = 0;
      for (EmojiTextSupport.Segment segment : EmojiTextSupport.split(text)) {
        if (segment.emoji()) {
          SimpleAttributeSet attrs = new SimpleAttributeSet();
          EmojiFontSupport.applyEmojiRunFont(attrs);
          doc.setCharacterAttributes(offset, segment.text().length(), attrs, false);
        }
        offset += segment.text().length();
      }
    } catch (Exception ex) {
      log.debug("[MessageInputPanel] emoji restyle failed", ex);
    }
  }

  public Flowable<String> outboundMessages() {
    return outbound.onBackpressureBuffer();
  }

  private void clearInputCharacterBackground() {
    clearInputDefaultCharacterBackground();
    if (input.getDocument() instanceof StyledDocument doc) {
      clearInputDocumentCharacterBackgrounds(doc);
    }
  }

  private void clearInputDefaultCharacterBackground() {
    input.getInputAttributes().removeAttribute(StyleConstants.Background);
  }

  private static void clearInputDocumentCharacterBackgrounds(StyledDocument doc) {
    int len = doc.getLength();
    int offset = 0;
    while (offset < len) {
      Element element = doc.getCharacterElement(offset);
      if (element == null) {
        break;
      }

      int start = Math.max(0, element.getStartOffset());
      int end = Math.min(len, element.getEndOffset());
      if (end <= start) {
        offset++;
        continue;
      }

      SimpleAttributeSet attrs = new SimpleAttributeSet(element.getAttributes());
      attrs.removeAttribute(StyleConstants.Background);
      doc.setCharacterAttributes(start, end - start, attrs, true);
      offset = end;
    }
  }

  private void emit() {
    String msg = input.getText().trim();
    if (msg.isEmpty()) return;

    MessageInputComposeSupport.TransformResult tr = composeSupport.transformOutgoing(msg);
    String outboundLine = tr.outboundLine();
    boolean consumeReplyCompose = tr.consumeReplyCompose();

    if (currentBackendUiProfile().isMatrixServer()) {
      // Matrix uses an explicit typing=false update rather than IRC's implicit message reset.
      flushTypingDone();
    } else {
      typingSupport.onMessageSubmitted();
    }
    historySupport.addToHistory(msg);
    // Leaving history-browse mode before clearing ensures draft persistence isn't polluted.
    historySupport.clearBrowseState();

    programmaticEdit = true;
    try {
      input.setText("");
    } finally {
      programmaticEdit = false;
    }
    undoSupport.discardAllEdits();

    outbound.onNext(outboundLine);

    if (consumeReplyCompose) {
      composeSupport.clearReplyComposeInternal(false, false);
    }
  }

  private List<File> normalizeUploadFiles(List<File> files) {
    if (files == null || files.isEmpty()) return List.of();
    ArrayList<File> out = new ArrayList<>(files.size());
    for (File file : files) {
      if (file != null) out.add(file);
    }
    if (out.isEmpty()) return List.of();
    return List.copyOf(out);
  }

  private String consumeDraftCaptionForUpload() {
    String caption = input.getText().trim();
    if (caption.isEmpty()) {
      return "";
    }
    flushTypingDone();
    historySupport.clearBrowseState();
    runProgrammaticEdit(() -> input.setText(""));
    undoSupport.discardAllEdits();
    return caption;
  }

  private void emitOutboundLine(String line) {
    String outboundLine = Objects.toString(line, "").trim();
    if (outboundLine.isEmpty()) return;
    outbound.onNext(outboundLine);
  }

  private void refreshUploadUxStateOnEdt() {
    if (SwingUtilities.isEventDispatchThread()) {
      refreshUploadUxState();
      return;
    }
    SwingUtilities.invokeLater(this::refreshUploadUxState);
  }

  private void refreshUploadUxState() {
    applyUploadActionPresentation(uploadUxModeForActiveServer().presentation());
    revalidate();
    repaint();
  }

  private void applyUploadActionPresentation(
      MessageInputUploadUxMode.ActionPresentation presentation) {
    if (presentation == null) return;
    attach.setVisible(presentation.attachVisible());
    attach.setToolTipText(presentation.attachTooltip());
    if (attach.getAccessibleContext() != null) {
      attach
          .getAccessibleContext()
          .setAccessibleDescription(presentation.attachAccessibleDescription());
    }
  }

  private MessageInputUploadUxMode uploadUxModeForActiveServer() {
    BackendUiProfile profile = backendUiProfile;
    return profile != null && profile.isMatrixServer() ? matrixUploadUxMode : ircUploadUxMode;
  }

  private final class UploadTransferHandler extends TransferHandler {
    private final TransferHandler fallback;

    private UploadTransferHandler(TransferHandler fallback) {
      this.fallback = fallback;
    }

    @Override
    public boolean canImport(TransferSupport support) {
      if (support != null && support.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
        MessageInputUploadUxMode mode = uploadUxModeForActiveServer();
        if (!mode.canImportFileDrop(uploadUxContext)) {
          return support != null && fallback != null && fallback.canImport(support);
        }
        return true;
      }
      return support != null && fallback != null && fallback.canImport(support);
    }

    @Override
    public boolean importData(TransferSupport support) {
      if (support != null && support.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
        try {
          Transferable transferable = support.getTransferable();
          Object payload = transferable.getTransferData(DataFlavor.javaFileListFlavor);
          if (!(payload instanceof List<?> rawFiles) || rawFiles.isEmpty()) {
            return false;
          }
          ArrayList<File> files = new ArrayList<>(rawFiles.size());
          for (Object raw : rawFiles) {
            if (raw instanceof File file) {
              files.add(file);
            }
          }
          if (files.isEmpty()) return false;
          MessageInputUploadUxMode mode = uploadUxModeForActiveServer();
          return mode.importFileDrop(uploadUxContext, files);
        } catch (Exception ex) {
          log.debug("[MessageInputPanel] file drop import failed", ex);
          return false;
        }
      }
      return support != null && fallback != null && fallback.importData(support);
    }

    @Override
    public int getSourceActions(JComponent c) {
      return fallback != null ? fallback.getSourceActions(c) : super.getSourceActions(c);
    }

    @Override
    public void exportToClipboard(JComponent comp, Clipboard clip, int action)
        throws IllegalStateException {
      if (fallback != null) {
        fallback.exportToClipboard(comp, clip, action);
        return;
      }
      super.exportToClipboard(comp, clip, action);
    }

    @Override
    public void exportAsDrag(JComponent comp, java.awt.event.InputEvent e, int action) {
      if (fallback != null) {
        fallback.exportAsDrag(comp, e, action);
        return;
      }
      super.exportAsDrag(comp, e, action);
    }
  }

  private final class MessageInputUploadUxContext implements MessageInputUploadUxMode.Context {
    @Override
    public JComponent ownerComponent() {
      return MessageInputPanel.this;
    }

    @Override
    public boolean isInputEditable() {
      return MessageInputPanel.this.isInputEditable();
    }

    @Override
    public List<File> normalizeUploadFiles(List<File> files) {
      return MessageInputPanel.this.normalizeUploadFiles(files);
    }

    @Override
    public String consumeDraftCaptionForUpload() {
      return MessageInputPanel.this.consumeDraftCaptionForUpload();
    }

    @Override
    public void emitOutboundLine(String line) {
      MessageInputPanel.this.emitOutboundLine(line);
    }
  }

  public void beginReplyCompose(String ircTarget, String messageId) {
    composeSupport.beginReplyCompose(ircTarget, messageId);
  }

  public void beginReplyCompose(
      String ircTarget, String messageId, String previewText, Runnable jumpAction) {
    composeSupport.beginReplyCompose(ircTarget, messageId, previewText, jumpAction);
  }

  public void clearReplyCompose() {
    composeSupport.clearReplyCompose();
  }

  public void openQuickReactionPicker(String ircTarget, String messageId) {
    composeSupport.openQuickReactionPicker(ircTarget, messageId);
  }

  public void setQuickReactionCommandResolver(
      MessageInputComposeSupport.ReactionCommandResolver resolver) {
    composeSupport.setQuickReactionCommandResolver(resolver);
  }

  public void setBackendUiProfile(BackendUiProfile backendUiProfile) {
    this.backendUiProfile =
        backendUiProfile == null ? BackendUiProfile.ircOnly("") : backendUiProfile;
    refreshUploadUxStateOnEdt();
  }

  private BackendUiProfile currentBackendUiProfile() {
    BackendUiProfile profile = backendUiProfile;
    return profile == null ? BackendUiProfile.ircOnly("") : profile;
  }

  /** Called when this input becomes the active typing surface (focus or click). */
  public void setOnActivated(Runnable onActivated) {
    this.onActivated = onActivated == null ? () -> {} : onActivated;
  }

  public void setOnDraftChanged(Consumer<String> onDraftChanged) {
    this.onDraftChanged = onDraftChanged == null ? t -> {} : onDraftChanged;
  }

  public void setOnTypingStateChanged(Consumer<String> onTypingStateChanged) {
    typingSupport.setOnTypingStateChanged(onTypingStateChanged);
  }

  public void flushTypingDone() {
    if (!SwingUtilities.isEventDispatchThread()) {
      SwingUtilities.invokeLater(this::flushTypingDone);
      return;
    }
    typingSupport.flushTypingDone();
  }

  public void flushTypingForBufferSwitch() {
    if (!SwingUtilities.isEventDispatchThread()) {
      SwingUtilities.invokeLater(this::flushTypingForBufferSwitch);
      return;
    }
    typingSupport.flushTypingForBufferSwitch();
  }

  private void fireDraftChanged() {
    try {
      onDraftChanged.accept(getDraftText());
    } catch (Exception ex) {
      log.warn("[MessageInputPanel] remove LAF listener failed", ex);
    }
  }

  private void fireActivated() {
    try {
      onActivated.run();
    } catch (Exception ex) {
      log.warn("[MessageInputPanel] remove LAF listener failed", ex);
    }
  }

  private void runOutboundTranslationRequested() {
    try {
      onOutboundTranslationRequested.run();
    } catch (Exception ex) {
      log.warn("[MessageInputPanel] outbound translation callback failed", ex);
    }
  }

  public boolean showRemoteTypingIndicator(String nick, String state) {
    int beforeHeight = inputAreaHeightPx();
    boolean wasVisible = typingBanner.isVisible();
    typingSupport.showRemoteTypingIndicator(nick, state);
    int afterHeight = inputAreaHeightPx();
    // While typing banners are active, Swing layout can shift asynchronously (banner text / dots),
    // so we treat updates as geometry-affecting to keep transcript tail anchoring reliable.
    return (wasVisible != typingBanner.isVisible())
        || (beforeHeight != afterHeight)
        || wasVisible
        || typingBanner.isVisible();
  }

  public boolean clearRemoteTypingIndicator() {
    int beforeHeight = inputAreaHeightPx();
    boolean wasVisible = typingBanner.isVisible();
    typingSupport.clearRemoteTypingIndicator();
    int afterHeight = inputAreaHeightPx();
    return (wasVisible != typingBanner.isVisible())
        || (beforeHeight != afterHeight)
        || wasVisible
        || typingBanner.isVisible();
  }

  private int inputAreaHeightPx() {
    int h = getHeight();
    if (h > 0) return h;
    Dimension pref = getPreferredSize();
    return pref != null ? Math.max(0, pref.height) : 0;
  }

  public void setTypingSignalAvailable(boolean available) {
    if (SwingUtilities.isEventDispatchThread()) {
      typingSupport.setTypingSignalAvailable(available);
    } else {
      SwingUtilities.invokeLater(() -> typingSupport.setTypingSignalAvailable(available));
    }
  }

  public void onLocalTypingIndicatorSent(String state) {
    if (SwingUtilities.isEventDispatchThread()) {
      typingSupport.onLocalTypingIndicatorSent(state);
    } else {
      SwingUtilities.invokeLater(() -> typingSupport.onLocalTypingIndicatorSent(state));
    }
  }

  public void onLocalTypingIndicatorFailed(String state) {
    if (SwingUtilities.isEventDispatchThread()) {
      typingSupport.onLocalTypingIndicatorFailed(state);
    } else {
      SwingUtilities.invokeLater(() -> typingSupport.onLocalTypingIndicatorFailed(state));
    }
  }

  /**
   * Normalize staged IRCv3 /quote drafts against currently negotiated capabilities.
   *
   * <p>This exits reply/react prefill modes when the backing capability is disabled mid-session.
   *
   * @return true when the draft text changed.
   */
  public boolean normalizeIrcv3DraftForCapabilities(
      boolean replySupported, boolean reactSupported) {
    boolean changed = false;
    String before = getDraftText();
    String after = normalizeIrcv3DraftForCapabilities(before, replySupported, reactSupported);
    if (!Objects.equals(before, after)) {
      setDraftText(after);
      changed = true;
    }
    if (!replySupported && composeSupport.hasReplyCompose()) {
      composeSupport.clearReplyComposeInternal(false, false);
      changed = true;
    }
    return changed;
  }

  public static String normalizeIrcv3DraftForCapabilities(
      String draft, boolean replySupported, boolean reactSupported) {
    String reactionNormalized =
        Ircv3ReactionDraftPolicy.normalizeForCapabilities(draft, replySupported, reactSupported);
    return Ircv3ReplyDraftPolicy.normalizeForCapability(reactionNormalized, replySupported);
  }

  public void setInputEnabled(boolean enabled) {
    input.setEditable(enabled);
    input.setEnabled(enabled);
    attach.setEnabled(enabled);
    refreshOutboundTranslationButtonState();
    send.setEnabled(enabled);
    applyInputSurfaceCursor();
    if (!enabled) {
      flushTypingDone();
      clearRemoteTypingIndicator();
      composeSupport.onInputDisabled();
    }
    hintPopupSupport.updateHint();
    nickCompletionSupport.markUiDirty();
    spellcheckHoverPopupSupport.onInputEnabledChanged(enabled);
    spellcheckSupport.onInputEnabledChanged(enabled);
  }

  public String getDraftText() {
    return historySupport.getDraftText();
  }

  public void setDraftText(String text) {
    typingSupport.onDraftTextSetProgrammatically();
    composeSupport.onDraftTextSetProgrammatically();
    historySupport.setDraftText(text);
  }

  public void setOutboundTranslationActionVisible(boolean visible) {
    if (!SwingUtilities.isEventDispatchThread()) {
      SwingUtilities.invokeLater(() -> setOutboundTranslationActionVisible(visible));
      return;
    }
    outboundTranslationActionVisible = visible;
    refreshOutboundTranslationButtonState();
  }

  public void setOnOutboundTranslationRequested(Runnable onOutboundTranslationRequested) {
    this.onOutboundTranslationRequested =
        onOutboundTranslationRequested == null ? () -> {} : onOutboundTranslationRequested;
  }

  private void refreshOutboundTranslationButtonState() {
    translate.setVisible(outboundTranslationActionVisible);
    translate.setEnabled(outboundTranslationActionVisible && isInputEditable());
    revalidate();
    repaint();
  }

  public boolean isInputEditable() {
    return input.isEnabled() && input.isEditable();
  }

  public boolean canUndo() {
    if (!isInputEditable()) return false;
    undoSupport.refreshActions();
    Action action = undoSupport.getUndoAction();
    return action != null && action.isEnabled();
  }

  public boolean canRedo() {
    if (!isInputEditable()) return false;
    undoSupport.refreshActions();
    Action action = undoSupport.getRedoAction();
    return action != null && action.isEnabled();
  }

  public boolean undo() {
    if (!canUndo()) return false;
    Action action = undoSupport.getUndoAction();
    if (action == null || !action.isEnabled()) return false;
    action.actionPerformed(new ActionEvent(input, ActionEvent.ACTION_PERFORMED, "menuUndo"));
    input.requestFocusInWindow();
    return true;
  }

  public boolean redo() {
    if (!canRedo()) return false;
    Action action = undoSupport.getRedoAction();
    if (action == null || !action.isEnabled()) return false;
    action.actionPerformed(new ActionEvent(input, ActionEvent.ACTION_PERFORMED, "menuRedo"));
    input.requestFocusInWindow();
    return true;
  }

  public boolean canCut() {
    return isInputEditable() && hasSelection();
  }

  public boolean cutSelection() {
    if (!canCut()) return false;
    input.cut();
    input.requestFocusInWindow();
    return true;
  }

  public boolean canCopy() {
    return input.isEnabled() && hasSelection();
  }

  public boolean copySelection() {
    if (!canCopy()) return false;
    input.copy();
    input.requestFocusInWindow();
    return true;
  }

  public boolean canPaste() {
    return isInputEditable() && clipboardHasText();
  }

  public boolean pasteFromClipboard() {
    if (!canPaste()) return false;
    input.paste();
    input.requestFocusInWindow();
    return true;
  }

  public boolean canDeleteForward() {
    if (!isInputEditable()) return false;
    if (hasSelection()) return true;
    int caret = input.getCaretPosition();
    return caret < input.getDocument().getLength();
  }

  public boolean deleteForward() {
    if (!canDeleteForward()) return false;
    int start = Math.min(input.getSelectionStart(), input.getSelectionEnd());
    int end = Math.max(input.getSelectionStart(), input.getSelectionEnd());
    try {
      if (start != end) {
        input.getDocument().remove(start, end - start);
        input.setCaretPosition(start);
      } else {
        int caret = input.getCaretPosition();
        input.getDocument().remove(caret, 1);
      }
      input.requestFocusInWindow();
      return true;
    } catch (BadLocationException ex) {
      return false;
    }
  }

  public boolean canSelectAllInput() {
    if (!input.isEnabled()) return false;
    int len = input.getDocument().getLength();
    if (len <= 0) return false;
    int start = Math.min(input.getSelectionStart(), input.getSelectionEnd());
    int end = Math.max(input.getSelectionStart(), input.getSelectionEnd());
    return !(start == 0 && end == len);
  }

  public boolean selectAllInput() {
    if (!canSelectAllInput()) return false;
    input.selectAll();
    input.requestFocusInWindow();
    return true;
  }

  public boolean canClearInput() {
    return isInputEditable() && input.getDocument().getLength() > 0;
  }

  public boolean clearInput() {
    if (!canClearInput()) return false;
    historySupport.clearBrowseState();
    input.setText("");
    input.requestFocusInWindow();
    return true;
  }

  public boolean isHistoryMenuEnabled() {
    return historySupport.menuState(isInputEditable()).menuEnabled;
  }

  public boolean canHistoryPrev() {
    return historySupport.menuState(isInputEditable()).canPrev;
  }

  public boolean canHistoryNext() {
    return historySupport.menuState(isInputEditable()).canNext;
  }

  public boolean canClearCommandHistory() {
    return historySupport.menuState(isInputEditable()).canClear;
  }

  public boolean historyPrev() {
    if (!canHistoryPrev()) return false;
    historySupport.browsePrev();
    input.requestFocusInWindow();
    return true;
  }

  public boolean historyNext() {
    if (!canHistoryNext()) return false;
    historySupport.browseNext();
    input.requestFocusInWindow();
    return true;
  }

  public boolean clearCommandHistory() {
    if (!canClearCommandHistory()) return false;
    historySupport.clearHistory();
    input.requestFocusInWindow();
    return true;
  }

  public boolean insertTextAtCaret(String text) {
    String t = Objects.toString(text, "");
    if (t.isEmpty()) return false;
    if (!isInputEditable()) return false;
    input.replaceSelection(t);
    input.requestFocusInWindow();
    return true;
  }

  public boolean insertPrefixOrWrapSelection(String prefix, String suffix) {
    String p = Objects.toString(prefix, "");
    String s = Objects.toString(suffix, "");
    if (p.isEmpty() && s.isEmpty()) return false;
    if (!isInputEditable()) return false;

    int start = Math.min(input.getSelectionStart(), input.getSelectionEnd());
    int end = Math.max(input.getSelectionStart(), input.getSelectionEnd());
    if (start < end) {
      String selected = Objects.toString(input.getSelectedText(), "");
      input.replaceSelection(p + selected + s);
    } else {
      input.replaceSelection(p);
    }
    input.requestFocusInWindow();
    return true;
  }

  public void focusInput() {
    if (!input.isEnabled()) return;
    input.requestFocusInWindow();
    try {
      input.setCaretPosition(input.getDocument().getLength());
    } catch (Exception ex) {
      log.warn("[MessageInputPanel] remove LAF listener failed", ex);
    }
  }

  private boolean hasSelection() {
    int start = Math.min(input.getSelectionStart(), input.getSelectionEnd());
    int end = Math.max(input.getSelectionStart(), input.getSelectionEnd());
    return start != end;
  }

  private static boolean clipboardHasText() {
    try {
      Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
      if (clipboard == null) return false;
      Transferable transfer = clipboard.getContents(null);
      return transfer != null && transfer.isDataFlavorSupported(DataFlavor.stringFlavor);
    } catch (Exception ignored) {
      return false;
    }
  }
}

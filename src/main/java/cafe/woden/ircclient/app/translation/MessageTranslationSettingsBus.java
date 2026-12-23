package cafe.woden.ircclient.app.translation;

import cafe.woden.ircclient.app.api.MessageTranslationSettingsPort;
import cafe.woden.ircclient.config.IrcProperties;
import cafe.woden.ircclient.util.ObservableSettings;
import org.jmolecules.architecture.layered.ApplicationLayer;
import org.springframework.stereotype.Component;

/** Holds the current message translation settings for dispatcher and backend adapters. */
@Component
@ApplicationLayer
public class MessageTranslationSettingsBus
    extends ObservableSettings<IrcProperties.Client.Translation>
    implements MessageTranslationSettingsProvider, MessageTranslationSettingsPort {

  public MessageTranslationSettingsBus(IrcProperties properties) {
    super(sanitize(properties != null ? properties.client().translation() : null));
  }

  @Override
  public MessageTranslationSettingsSnapshot snapshot() {
    return snapshot(get());
  }

  @Override
  public void set(IrcProperties.Client.Translation next) {
    super.set(sanitize(next));
  }

  public static MessageTranslationSettingsSnapshot snapshot(
      IrcProperties.Client.Translation translation) {
    IrcProperties.Client.Translation safe = sanitize(translation);
    return new MessageTranslationSettingsSnapshot(
        safe.enabled(),
        translationMode(safe.mode()),
        safe.backendId(),
        safe.endpoint(),
        safe.apiKey(),
        safe.sourceLanguage(),
        safe.targetLanguage(),
        safe.translateUnknownMessages(),
        safe.detectAllLanguages(),
        safe.detectionLanguages(),
        safe.requestTimeoutMs(),
        safe.maxRequestChars(),
        safe.maxConcurrentRequests());
  }

  private static MessageTranslationSettingsSnapshot.Mode translationMode(
      IrcProperties.Client.Translation.Mode mode) {
    if (mode == IrcProperties.Client.Translation.Mode.MANUAL) {
      return MessageTranslationSettingsSnapshot.Mode.MANUAL;
    }
    return MessageTranslationSettingsSnapshot.Mode.AUTO;
  }

  private static IrcProperties.Client.Translation sanitize(IrcProperties.Client.Translation value) {
    if (value != null) {
      return value;
    }
    return new IrcProperties.Client.Translation(
        false,
        IrcProperties.Client.Translation.Mode.AUTO,
        "",
        "",
        "",
        "auto",
        "",
        null,
        10_000,
        4_000,
        2);
  }
}

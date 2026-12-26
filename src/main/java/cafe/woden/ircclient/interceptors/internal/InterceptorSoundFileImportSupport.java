package cafe.woden.ircclient.interceptors.internal;

import cafe.woden.ircclient.notify.api.sound.CustomSoundFileImportSupport;
import cafe.woden.ircclient.notify.spi.CustomSoundFileExtensionProvider;
import java.io.File;
import java.nio.file.Path;
import java.util.List;

final class InterceptorSoundFileImportSupport {

  private InterceptorSoundFileImportSupport() {}

  static String importToRuntimeDir(
      Path runtimeConfigPath,
      File source,
      List<? extends CustomSoundFileExtensionProvider> extensionProviders)
      throws Exception {
    return CustomSoundFileImportSupport.importToRuntimeDir(
        runtimeConfigPath,
        source,
        extensionProviders,
        "interceptor",
        "Invalid file name",
        null,
        null);
  }
}

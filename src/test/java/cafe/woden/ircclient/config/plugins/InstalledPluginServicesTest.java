package cafe.woden.ircclient.config.plugins;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cafe.woden.ircclient.app.commands.spi.BackendNamedCommandHandler;
import cafe.woden.ircclient.app.commands.spi.BackendNamedCommandParseResult;
import cafe.woden.ircclient.config.api.RuntimeConfigPathPort;
import cafe.woden.ircclient.plugin.spi.IrcafePluginManifest;
import cafe.woden.ircclient.util.CompiledPluginJarSupport;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InstalledPluginServicesTest {

  private static final String REAL_PLUGIN_PROVIDER_CLASS =
      "plugin.installed.RuntimeBackendNamedCommandHandler";

  @TempDir Path tempDir;

  @Test
  void loadsServicesFromPluginsNextToRuntimeConfig() throws Exception {
    Path runtimeConfigDirectory = Files.createDirectories(tempDir.resolve("config-home/ircafe"));
    Path pluginDir =
        Files.createDirectories(
            runtimeConfigDirectory.resolve(IrcafePluginManifest.DEFAULT_PLUGIN_DIRECTORY_NAME));
    CompiledPluginJarSupport.writePluginJar(
        pluginDir.resolve("backendping.jar"),
        REAL_PLUGIN_PROVIDER_CLASS,
        pluginProviderSource(),
        BackendNamedCommandHandler.class.getName(),
        CompiledPluginJarSupport.compatibleManifest("installed-plugin", "1.0.0"));
    RuntimeConfigPathPort runtimeConfigPathPort =
        () -> runtimeConfigDirectory.resolve("ircafe.yml");

    InstalledPluginServices installedPlugins = new InstalledPluginServices(runtimeConfigPathPort);
    try {
      List<BackendNamedCommandHandler> services =
          installedPlugins.loadInstalledServices(BackendNamedCommandHandler.class, List.of());

      assertEquals(
          runtimeConfigDirectory.resolve(IrcafePluginManifest.DEFAULT_PLUGIN_DIRECTORY_NAME),
          installedPlugins.pluginDirectory());
      assertEquals(1, installedPlugins.installedPlugins().size());
      assertEquals("installed-plugin", installedPlugins.installedPlugins().getFirst().pluginId());
      assertTrue(installedPlugins.pluginProblems().isEmpty());
      assertTrue(
          services.stream()
              .anyMatch(
                  service -> REAL_PLUGIN_PROVIDER_CLASS.equals(service.getClass().getName())));
    } finally {
      installedPlugins.shutdown();
    }
  }

  @Test
  void keepsHealthyPluginProvidersWhenAnotherPluginProviderIsInvalid() throws Exception {
    Path runtimeConfigDirectory = Files.createDirectories(tempDir.resolve("broken-plugins/ircafe"));
    Path pluginDir =
        Files.createDirectories(
            runtimeConfigDirectory.resolve(IrcafePluginManifest.DEFAULT_PLUGIN_DIRECTORY_NAME));
    CompiledPluginJarSupport.writePluginJar(
        pluginDir.resolve("healthy-provider.jar"),
        REAL_PLUGIN_PROVIDER_CLASS,
        pluginProviderSource(),
        BackendNamedCommandHandler.class.getName(),
        CompiledPluginJarSupport.compatibleManifest("healthy-plugin", "1.0.0"));
    writeBrokenProviderJar(pluginDir.resolve("broken-provider.jar"), "broken-plugin");
    RuntimeConfigPathPort runtimeConfigPathPort =
        () -> runtimeConfigDirectory.resolve("ircafe.yml");

    InstalledPluginServices installedPlugins = new InstalledPluginServices(runtimeConfigPathPort);
    try {
      BackendNamedCommandHandler builtInHandler = new BuiltInBackendNamedCommandHandler();

      List<BackendNamedCommandHandler> services =
          installedPlugins.loadInstalledServices(
              BackendNamedCommandHandler.class, List.of(builtInHandler));

      assertTrue(services.contains(builtInHandler));
      assertEquals(2, installedPlugins.installedPlugins().size());
      assertTrue(
          services.stream()
              .anyMatch(
                  service -> REAL_PLUGIN_PROVIDER_CLASS.equals(service.getClass().getName())));
      assertTrue(
          services.stream()
              .noneMatch(service ->
                  "plugin.installed.MissingBackendNamedCommandHandler"
                      .equals(service.getClass().getName())));
      assertEquals(1, installedPlugins.pluginProblems().size());
      assertTrue(installedPlugins.pluginProblems().getFirst().summary().contains("broken-plugin"));
      assertTrue(
          installedPlugins.pluginProblems().getFirst().details().contains("broken-provider.jar"));
      assertTrue(installedPlugins.pluginProblems().getFirst().details().contains("Error type:"));
    } finally {
      installedPlugins.shutdown();
    }
  }

  @Test
  void recordsDuplicateDeclaredPluginIdsWithoutLoadingDuplicateJar() throws Exception {
    Path runtimeConfigDirectory =
        Files.createDirectories(tempDir.resolve("duplicate-plugins/ircafe"));
    Path pluginDir =
        Files.createDirectories(
            runtimeConfigDirectory.resolve(IrcafePluginManifest.DEFAULT_PLUGIN_DIRECTORY_NAME));
    CompiledPluginJarSupport.writePluginJar(
        pluginDir.resolve("duplicate-one.jar"),
        REAL_PLUGIN_PROVIDER_CLASS,
        pluginProviderSource(),
        BackendNamedCommandHandler.class.getName(),
        CompiledPluginJarSupport.compatibleManifest("duplicate-plugin", "1.0.0"));
    CompiledPluginJarSupport.writePluginJar(
        pluginDir.resolve("duplicate-two.jar"),
        REAL_PLUGIN_PROVIDER_CLASS,
        pluginProviderSource(),
        BackendNamedCommandHandler.class.getName(),
        CompiledPluginJarSupport.compatibleManifest("duplicate-plugin", "2.0.0"));
    RuntimeConfigPathPort runtimeConfigPathPort =
        () -> runtimeConfigDirectory.resolve("ircafe.yml");

    InstalledPluginServices installedPlugins = new InstalledPluginServices(runtimeConfigPathPort);
    try {
      List<BackendNamedCommandHandler> services =
          installedPlugins.loadInstalledServices(BackendNamedCommandHandler.class, List.of());

      assertEquals(1, installedPlugins.installedPlugins().size());
      assertEquals("duplicate-plugin", installedPlugins.installedPlugins().getFirst().pluginId());
      assertEquals("1.0.0", installedPlugins.installedPlugins().getFirst().pluginVersion());
      assertEquals(1, installedPlugins.pluginProblems().size());
      assertTrue(
          installedPlugins.pluginProblems().getFirst().summary().contains("duplicate-plugin"));
      assertTrue(
          installedPlugins.pluginProblems().getFirst().details().contains("duplicate-one.jar"));
      assertTrue(
          installedPlugins.pluginProblems().getFirst().details().contains("duplicate-two.jar"));
      assertEquals(
          1,
          services.stream()
              .filter(service -> REAL_PLUGIN_PROVIDER_CLASS.equals(service.getClass().getName()))
              .count());
    } finally {
      installedPlugins.shutdown();
    }
  }

  @Test
  void exposesImplementationVersionFallbackInInstalledPluginDescriptor() throws Exception {
    Path runtimeConfigDirectory =
        Files.createDirectories(tempDir.resolve("implementation-version/ircafe"));
    Path pluginDir =
        Files.createDirectories(
            runtimeConfigDirectory.resolve(IrcafePluginManifest.DEFAULT_PLUGIN_DIRECTORY_NAME));
    CompiledPluginJarSupport.writePluginJar(
        pluginDir.resolve("implementation-version-provider.jar"),
        REAL_PLUGIN_PROVIDER_CLASS,
        pluginProviderSource(),
        BackendNamedCommandHandler.class.getName(),
        CompiledPluginJarSupport.compatibleManifestUsingImplementationVersion(
            "implementation-version-plugin", "7.8.9"));
    RuntimeConfigPathPort runtimeConfigPathPort =
        () -> runtimeConfigDirectory.resolve("ircafe.yml");

    InstalledPluginServices installedPlugins = new InstalledPluginServices(runtimeConfigPathPort);
    try {
      assertEquals(1, installedPlugins.installedPlugins().size());
      assertEquals(
          "implementation-version-plugin",
          installedPlugins.installedPlugins().getFirst().pluginId());
      assertEquals("7.8.9", installedPlugins.installedPlugins().getFirst().pluginVersion());
      assertTrue(installedPlugins.pluginProblems().isEmpty());
    } finally {
      installedPlugins.shutdown();
    }
  }

  @Test
  void keepsHealthyPluginWhenAnotherDeclaredPluginManifestIsInvalid() throws Exception {
    Path runtimeConfigDirectory =
        Files.createDirectories(tempDir.resolve("invalid-manifest/ircafe"));
    Path pluginDir =
        Files.createDirectories(
            runtimeConfigDirectory.resolve(IrcafePluginManifest.DEFAULT_PLUGIN_DIRECTORY_NAME));
    CompiledPluginJarSupport.writePluginJar(
        pluginDir.resolve("healthy-provider.jar"),
        REAL_PLUGIN_PROVIDER_CLASS,
        pluginProviderSource(),
        BackendNamedCommandHandler.class.getName(),
        CompiledPluginJarSupport.compatibleManifest("healthy-plugin", "1.0.0"));
    writeInvalidDeclaredPluginJar(pluginDir.resolve("invalid-plugin.jar"), "invalid-plugin");
    RuntimeConfigPathPort runtimeConfigPathPort =
        () -> runtimeConfigDirectory.resolve("ircafe.yml");

    InstalledPluginServices installedPlugins = new InstalledPluginServices(runtimeConfigPathPort);
    try {
      List<BackendNamedCommandHandler> services =
          installedPlugins.loadInstalledServices(BackendNamedCommandHandler.class, List.of());

      assertEquals(1, installedPlugins.installedPlugins().size());
      assertEquals("healthy-plugin", installedPlugins.installedPlugins().getFirst().pluginId());
      assertEquals(1, installedPlugins.pluginProblems().size());
      assertTrue(
          installedPlugins.pluginProblems().getFirst().details().contains("invalid-plugin.jar"));
      assertTrue(
          services.stream()
              .anyMatch(
                  service -> REAL_PLUGIN_PROVIDER_CLASS.equals(service.getClass().getName())));
    } finally {
      installedPlugins.shutdown();
    }
  }

  private static String pluginProviderSource() {
    return """
    package plugin.installed;

    import cafe.woden.ircclient.app.commands.spi.BackendNamedCommandHandler;
    import cafe.woden.ircclient.app.commands.spi.BackendNamedCommandParseResult;
    import java.util.Set;

    public final class RuntimeBackendNamedCommandHandler implements BackendNamedCommandHandler {
      @Override
      public Set<String> supportedCommandNames() {
        return Set.of("backendping");
      }

      @Override
      public BackendNamedCommandParseResult parse(String line, String matchedCommandName) {
        return new BackendNamedCommandParseResult(matchedCommandName, "");
      }
    }
    """;
  }

  private static void writeBrokenProviderJar(Path jarPath, String pluginId) throws IOException {
    var manifest = new java.util.jar.Manifest();
    var attributes = manifest.getMainAttributes();
    attributes.put(java.util.jar.Attributes.Name.MANIFEST_VERSION, "1.0");
    for (var entry : CompiledPluginJarSupport.compatibleManifest(pluginId, "1.0.0").entrySet()) {
      attributes.putValue(entry.getKey(), entry.getValue());
    }
    try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jarPath), manifest)) {
      out.putNextEntry(
          new JarEntry("META-INF/services/" + BackendNamedCommandHandler.class.getName()));
      out.write(
          "plugin.installed.MissingBackendNamedCommandHandler\n".getBytes(StandardCharsets.UTF_8));
      out.closeEntry();
    }
  }

  private static void writeInvalidDeclaredPluginJar(Path jarPath, String pluginId)
      throws IOException {
    var manifest = new java.util.jar.Manifest();
    var attributes = manifest.getMainAttributes();
    attributes.put(java.util.jar.Attributes.Name.MANIFEST_VERSION, "1.0");
    attributes.putValue(IrcafePluginManifest.PLUGIN_ID_ATTRIBUTE, pluginId);
    attributes.putValue(IrcafePluginManifest.PLUGIN_VERSION_ATTRIBUTE, "1.0.0");
    try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jarPath), manifest)) {
      out.putNextEntry(new JarEntry("plugin/metadata.txt"));
      out.write("invalid".getBytes(StandardCharsets.UTF_8));
      out.closeEntry();
    }
  }

  private static final class BuiltInBackendNamedCommandHandler
      implements BackendNamedCommandHandler {

    @Override
    public Set<String> supportedCommandNames() {
      return Set.of("built-in");
    }

    @Override
    public BackendNamedCommandParseResult parse(String line, String matchedCommandName) {
      return new BackendNamedCommandParseResult("built-in", "");
    }
  }
}

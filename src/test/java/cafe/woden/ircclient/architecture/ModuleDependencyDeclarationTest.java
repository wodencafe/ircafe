package cafe.woden.ircclient.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import cafe.woden.ircclient.IrcSwingApp;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModule;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.core.NamedInterface;

/**
 * Keeps every module's {@code allowedDependencies} equal to what the module really uses, and its
 * named interfaces limited to those another module or a plugin uses.
 *
 * <p>{@link ApplicationModules#verify()} alone leaves two gaps. It allows any module to use the
 * {@code sharedModules} of {@link IrcSwingApp} without declaring them, and it reads compiled
 * classes, from which javac has removed references to inlined constants. This test ignores the
 * shared-module exemption and reads imports as well.
 */
class ModuleDependencyDeclarationTest {

  private static final Path MAIN_SOURCES = Path.of("src/main/java");
  private static final Path PLUGIN_API_SOURCES = Path.of("ircafe-plugin-api/src/main/java");
  private static final Pattern PROJECT_IMPORT =
      Pattern.compile(
          "^import (?:static )?(cafe\\.woden\\.ircclient\\.(?:[a-z0-9_]+\\.)*[A-Z]\\w*)",
          Pattern.MULTILINE);

  private static ApplicationModules modules;

  /** Module name, to each dependency in {@code allowedDependencies} syntax, to one example use. */
  private static Map<String, Map<String, String>> usedDependencies;

  @BeforeAll
  static void collectUsedDependencies() throws IOException {
    modules = ApplicationModules.of(IrcSwingApp.class);
    usedDependencies = new TreeMap<>();
    for (ApplicationModule module : modules) {
      module.getDirectDependencies(modules).stream()
          // Inherited members are reported against the subclass's module; they are not its own
          // uses.
          .filter(dependency -> module.contains(dependency.getSourceType().getName()))
          .forEach(
              dependency ->
                  recordUse(
                      module,
                      dependency.getSourceType().getName(),
                      dependency.getTargetModule(),
                      dependency.getTargetType().getName()));
    }
    collectImports();
  }

  @Test
  void everyUsedDependencyIsDeclared() {
    Set<String> undeclared = new TreeSet<>();
    for (ApplicationModule module : modules) {
      List<String> declared = declaredDependencies(module);
      usesOf(module)
          .forEach(
              (dependency, example) -> {
                if (!declared.contains(dependency)) {
                  undeclared.add(module.getIdentifier() + " -> " + dependency + ": " + example);
                }
              });
    }

    assertThat(undeclared).as("dependencies missing from allowedDependencies").isEmpty();
  }

  @Test
  void everyDeclaredDependencyIsUsed() {
    Set<String> unused = new TreeSet<>();
    for (ApplicationModule module : modules) {
      for (String declared : declaredDependencies(module)) {
        if (!usesOf(module).containsKey(declared)) {
          unused.add(module.getIdentifier() + " -> " + declared);
        }
      }
    }

    assertThat(unused).as("allowed dependencies that no code in the module uses").isEmpty();
  }

  @Test
  void everyNamedInterfaceIsUsedByAnotherModule() {
    Set<String> used = new TreeSet<>();
    usedDependencies.values().forEach(uses -> used.addAll(uses.keySet()));

    Set<String> unused = new TreeSet<>();
    for (ApplicationModule module : modules) {
      module.getNamedInterfaces().stream()
          .filter(NamedInterface::isNamed)
          .filter(namedInterface -> !isPublishedToPlugins(namedInterface))
          .map(namedInterface -> module.getIdentifier() + "::" + namedInterface.getName())
          .filter(name -> !used.contains(name))
          .forEach(unused::add);
    }

    assertThat(unused).as("named interfaces that no other module uses").isEmpty();
  }

  /** Plugins use these types from outside this code base, so no module has to. */
  private static boolean isPublishedToPlugins(NamedInterface namedInterface) {
    return namedInterface
        .asJavaClasses()
        .map(type -> type.getName().replace('.', '/') + ".java")
        .anyMatch(source -> Files.exists(PLUGIN_API_SOURCES.resolve(source)));
  }

  private static void collectImports() throws IOException {
    List<Path> sources;
    try (var files = Files.walk(MAIN_SOURCES)) {
      sources = files.filter(file -> file.toString().endsWith(".java")).toList();
    }
    assertThat(sources).as("production sources under %s", MAIN_SOURCES).isNotEmpty();

    for (Path source : sources) {
      String path = MAIN_SOURCES.relativize(source).toString();
      String sourceType =
          path.substring(0, path.length() - ".java".length())
              .replace(source.getFileSystem().getSeparator(), ".");
      ApplicationModule module = modules.getModuleByType(sourceType).orElse(null);
      if (module == null) {
        continue;
      }
      Matcher imports = PROJECT_IMPORT.matcher(Files.readString(source));
      while (imports.find()) {
        String targetType = imports.group(1);
        modules
            .getModuleByType(targetType)
            .filter(target -> !target.equals(module))
            .ifPresent(target -> recordUse(module, sourceType, target, targetType));
      }
    }
  }

  private static void recordUse(
      ApplicationModule module, String sourceType, ApplicationModule target, String targetType) {
    Map<String, String> uses =
        usedDependencies.computeIfAbsent(
            module.getIdentifier().toString(), ignored -> new TreeMap<>());
    String example = sourceType + " uses " + targetType;
    boolean exposed = false;
    for (NamedInterface namedInterface : target.getNamedInterfaces()) {
      if (namedInterface.asJavaClasses().anyMatch(type -> type.getName().equals(targetType))) {
        String name = target.getIdentifier().toString();
        uses.putIfAbsent(
            namedInterface.isNamed() ? name + "::" + namedInterface.getName() : name, example);
        exposed = true;
      }
    }
    if (!exposed) {
      uses.putIfAbsent(target.getIdentifier() + " (not exposed)", example);
    }
  }

  private static Map<String, String> usesOf(ApplicationModule module) {
    return usedDependencies.getOrDefault(module.getIdentifier().toString(), Map.of());
  }

  private static List<String> declaredDependencies(ApplicationModule module) {
    return module
        .getBasePackage()
        .getAnnotation(org.springframework.modulith.ApplicationModule.class)
        .map(declaration -> List.of(declaration.allowedDependencies()))
        .orElse(List.of());
  }
}

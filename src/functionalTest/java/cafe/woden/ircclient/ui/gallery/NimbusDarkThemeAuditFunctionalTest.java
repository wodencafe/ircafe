package cafe.woden.ircclient.ui.gallery;

import static org.junit.jupiter.api.Assertions.assertTrue;

import cafe.woden.ircclient.ui.chat.ChatStyles;
import cafe.woden.ircclient.ui.chat.transcript.ChatTranscriptStore;
import cafe.woden.ircclient.ui.settings.theme.ThemeManager;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

/** Guards what the dark Nimbus variants actually paint, not just what UIManager reports. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class NimbusDarkThemeAuditFunctionalTest {

  private final ThemeManager themeManager =
      new ThemeManager(
          Mockito.mock(ChatStyles.class),
          Mockito.mock(ChatTranscriptStore.class),
          null,
          null,
          null);

  private final String initialLookAndFeelClassName =
      UIManager.getLookAndFeel() != null ? UIManager.getLookAndFeel().getClass().getName() : null;

  @ParameterizedTest
  @ValueSource(
      strings = {
        "nimbus-dark",
        "nimbus-dark-amber",
        "nimbus-dark-blue",
        "nimbus-dark-violet",
        "nimbus-dark-green",
        "nimbus-dark-orange",
        "nimbus-dark-magenta"
      })
  void stockWidgetsStayReadableAndUseTheVariantSelectionColour(String theme) throws Exception {
    assertNoFindings(theme, audit(theme));
  }

  /** Each variant must also hold after switching away from a differently tinted one. */
  @ParameterizedTest
  @ValueSource(strings = {"nimbus-dark", "nimbus-dark-amber", "nimbus-dark-green"})
  void variantSurvivesSwitchingFromAnotherVariant(String theme) throws Exception {
    audit("nimbus-dark-magenta");
    audit("nimbus-orange");
    assertNoFindings(theme, audit(theme));
  }

  @AfterAll
  void restoreLookAndFeel() throws Exception {
    if (initialLookAndFeelClassName == null || initialLookAndFeelClassName.isBlank()) return;
    SwingUtilities.invokeAndWait(
        () -> {
          try {
            themeManager.installLookAndFeel("nimbus");
            UIManager.setLookAndFeel(initialLookAndFeelClassName);
          } catch (Exception ignored) {
          }
        });
  }

  private ThemeGalleryAudit.Report audit(String theme) throws Exception {
    AtomicReference<ThemeGalleryAudit.Report> report = new AtomicReference<>();
    SwingUtilities.invokeAndWait(
        () -> {
          themeManager.installLookAndFeel(theme);
          report.set(ThemeGalleryAudit.run());
        });
    return report.get();
  }

  private static void assertNoFindings(String theme, ThemeGalleryAudit.Report report) {
    List<String> findings = report.findings();
    assertTrue(findings.isEmpty(), () -> theme + " paints:\n" + String.join("\n", findings) + "\n");
  }
}

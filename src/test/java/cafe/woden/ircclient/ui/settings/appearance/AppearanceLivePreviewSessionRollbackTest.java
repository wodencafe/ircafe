package cafe.woden.ircclient.ui.settings.appearance;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cafe.woden.ircclient.ui.settings.UiSettings;
import cafe.woden.ircclient.ui.settings.UiSettingsBus;
import cafe.woden.ircclient.ui.settings.UiSettingsTestFixtures;
import cafe.woden.ircclient.ui.settings.theme.ThemeManager;
import cafe.woden.ircclient.ui.settings.theme.spi.ThemeOption;
import cafe.woden.ircclient.ui.settings.theme.spi.ThemePack;
import cafe.woden.ircclient.ui.settings.theme.spi.ThemeTone;
import java.util.ArrayList;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class AppearanceLivePreviewSessionRollbackTest {

  @Test
  void cancellingAfterPreviewingAnotherThemeReinstallsTheSavedOne() throws Exception {
    ThemeManager themeManager = themeManager();
    AppearancePreferencesSection section = section(themeManager);
    try {
      SwingUtilities.invokeAndWait(() -> section.theme().combo.setSelectedItem("nimbus"));
      verify(themeManager, timeout(5_000)).applyTheme("nimbus");
      // Let the preview finish recording what it installed.
      SwingUtilities.invokeAndWait(() -> {});

      SwingUtilities.invokeAndWait(section.preview()::restoreCommittedAppearance);

      verify(themeManager).applyTheme("darcula");
    } finally {
      section.preview().close();
    }
  }

  @Test
  void cancellingWithoutPreviewingAnythingLeavesTheThemeAlone() throws Exception {
    ThemeManager themeManager = themeManager();
    AppearancePreferencesSection section = section(themeManager);
    try {
      SwingUtilities.invokeAndWait(section.preview()::restoreCommittedAppearance);

      verify(themeManager, never()).applyTheme(anyString());
    } finally {
      section.preview().close();
    }
  }

  private static ThemeManager themeManager() {
    ThemeManager themeManager = mock(ThemeManager.class);
    when(themeManager.supportedThemes())
        .thenReturn(
            new ThemeOption[] {
              new ThemeOption("darcula", "Darcula", ThemeTone.DARK, ThemePack.FLATLAF, true),
              new ThemeOption("nimbus", "Nimbus", ThemeTone.LIGHT, ThemePack.FLATLAF, true)
            });
    return themeManager;
  }

  /** A section whose saved settings name Darcula, as the settings bus does while previewing. */
  private static AppearancePreferencesSection section(ThemeManager themeManager) {
    UiSettings saved =
        UiSettingsTestFixtures.legacyBuilder()
            .autoConnectOnStart(false)
            .imageEmbedsMaxWidthPx(640)
            .imageEmbedsMaxHeightPx(480)
            .clientLineColorEnabled(false)
            .userhostDiscoveryEnabled(false)
            .build();
    UiSettingsBus settingsBus = mock(UiSettingsBus.class);
    when(settingsBus.get()).thenReturn(saved);
    return AppearancePreferencesSection.build(
        saved, new ArrayList<>(), settingsBus, themeManager, null, null, null);
  }
}

package cafe.woden.ircclient.ui.filter;

import cafe.woden.ircclient.config.api.FilterSettingsConfigPort;
import cafe.woden.ircclient.util.ObservableSettings;
import org.jmolecules.architecture.layered.InterfaceLayer;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/** Publishes the current filter settings snapshot. */
@Component
@InterfaceLayer
@Lazy
public class FilterSettingsBus extends ObservableSettings<FilterSettings> {

  public FilterSettingsBus(FilterSettingsConfigPort runtimeConfig) {
    super(fromSnapshot(runtimeConfig));
  }

  private static FilterSettings fromSnapshot(FilterSettingsConfigPort runtimeConfig) {
    if (runtimeConfig == null) {
      return FilterSettings.defaults();
    }
    FilterSettingsConfigPort.FilterSettingsSnapshot snapshot = runtimeConfig.readFilterSettings();
    if (snapshot == null) {
      return FilterSettings.defaults();
    }
    return new FilterSettings(
        snapshot.filtersEnabledByDefault(),
        snapshot.placeholdersEnabledByDefault(),
        snapshot.placeholdersCollapsedByDefault(),
        snapshot.placeholderMaxPreviewLines(),
        snapshot.placeholderMaxLinesPerRun(),
        snapshot.placeholderTooltipMaxTags(),
        snapshot.historyPlaceholderMaxRunsPerBatch(),
        snapshot.historyPlaceholdersEnabledByDefault(),
        snapshot.rules(),
        snapshot.overrides());
  }
}

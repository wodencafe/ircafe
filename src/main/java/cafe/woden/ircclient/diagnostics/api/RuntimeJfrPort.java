package cafe.woden.ircclient.diagnostics.api;

import java.nio.file.Path;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Status of the continuous JFR recording and on-demand snapshots of it. */
@ApplicationLayer
@SecondaryPort
public interface RuntimeJfrPort {

  record SnapshotReport(Path snapshotPath, String summary) {}

  String statusReport();

  SnapshotReport captureSnapshot();
}

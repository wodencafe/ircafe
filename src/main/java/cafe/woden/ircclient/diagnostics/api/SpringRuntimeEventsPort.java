package cafe.woden.ircclient.diagnostics.api;

import io.reactivex.rxjava3.core.Flowable;
import java.util.List;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Recent Spring runtime events, their change signal, and clearing them. */
@ApplicationLayer
@SecondaryPort
public interface SpringRuntimeEventsPort {

  List<RuntimeDiagnosticEvent> recentEvents(int limit);

  void clearEvents();

  Flowable<Long> changeStream();
}

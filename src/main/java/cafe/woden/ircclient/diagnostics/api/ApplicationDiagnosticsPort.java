package cafe.woden.ircclient.diagnostics.api;

import io.reactivex.rxjava3.core.Flowable;
import java.util.List;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** Recent application diagnostics events, their change signals, and clearing them. */
@ApplicationLayer
@SecondaryPort
public interface ApplicationDiagnosticsPort {

  List<RuntimeDiagnosticEvent> recentAssertjSwingEvents(int limit);

  List<RuntimeDiagnosticEvent> recentUnhandledErrorEvents(int limit);

  List<RuntimeDiagnosticEvent> recentJhiccupEvents(int limit);

  Flowable<Long> unhandledErrorChangeStream();

  Flowable<Long> assertjSwingChangeStream();

  Flowable<Long> jhiccupChangeStream();

  void clearAssertjSwingEvents();

  void clearUnhandledErrorEvents();

  void clearJhiccupEvents();
}

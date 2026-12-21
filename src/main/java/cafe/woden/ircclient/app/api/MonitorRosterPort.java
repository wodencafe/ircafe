package cafe.woden.ircclient.app.api;

import io.reactivex.rxjava3.core.Flowable;
import java.util.List;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.architecture.layered.ApplicationLayer;

/** App-facing port for persisting and mutating monitor nick rosters. */
@SecondaryPort
@ApplicationLayer
public interface MonitorRosterPort {

  enum ChangeKind {
    ADDED,
    REMOVED,
    REPLACED,
    CLEARED
  }

  record Change(String serverId, ChangeKind kind) {}

  /** Emits once for every change to a server's monitor roster. */
  Flowable<Change> changes();

  List<String> listNicks(String serverId);

  int addNicks(String serverId, List<String> rawNicks);

  int removeNicks(String serverId, List<String> rawNicks);

  int clearNicks(String serverId);

  List<String> parseNickInput(String rawInput);
}

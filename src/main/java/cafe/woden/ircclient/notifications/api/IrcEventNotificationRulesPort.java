package cafe.woden.ircclient.notifications.api;

import cafe.woden.ircclient.model.IrcEventNotificationRule;
import java.util.List;
import org.jmolecules.architecture.hexagonal.SecondaryPort;

/** Mutable contract exported for reading and updating IRC-event notification rules. */
@SecondaryPort
public interface IrcEventNotificationRulesPort {

  List<IrcEventNotificationRule> get();

  void set(List<IrcEventNotificationRule> next);
}

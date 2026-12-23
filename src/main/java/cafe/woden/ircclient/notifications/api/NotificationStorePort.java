package cafe.woden.ircclient.notifications.api;

import org.jmolecules.architecture.hexagonal.SecondaryPort;

/** Convenience facade combining read/write notification APIs for Swing wiring. */
@SecondaryPort
public interface NotificationStorePort extends NotificationQueryPort, NotificationCommandPort {}

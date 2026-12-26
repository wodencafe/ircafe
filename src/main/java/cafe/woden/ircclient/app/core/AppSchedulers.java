package cafe.woden.ircclient.app.core;

import cafe.woden.ircclient.util.SwingEdtScheduler;
import io.reactivex.rxjava3.core.Scheduler;

/** Shared schedulers for app-layer services. */
public final class AppSchedulers {

  private AppSchedulers() {}

  public static Scheduler edt() {
    return SwingEdtScheduler.edt();
  }
}

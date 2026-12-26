package cafe.woden.ircclient.ui.util;

import cafe.woden.ircclient.util.SwingEdtScheduler;
import io.reactivex.rxjava3.core.Scheduler;

/** RxJava scheduler that runs work on the Swing Event Dispatch Thread (EDT). */
public final class SwingEdt {
  private SwingEdt() {}

  public static Scheduler scheduler() {
    return SwingEdtScheduler.edt();
  }
}

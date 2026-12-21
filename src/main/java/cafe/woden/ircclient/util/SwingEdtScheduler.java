package cafe.woden.ircclient.util;

import io.reactivex.rxjava3.core.Scheduler;
import io.reactivex.rxjava3.schedulers.Schedulers;
import javax.swing.SwingUtilities;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** The single RxJava scheduler that runs work on the Swing Event Dispatch Thread (EDT). */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class SwingEdtScheduler {

  private static final Scheduler EDT = Schedulers.from(SwingUtilities::invokeLater);

  public static Scheduler edt() {
    return EDT;
  }
}

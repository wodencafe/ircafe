package cafe.woden.ircclient.util;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Holds a settings snapshot and tells listeners when it is replaced by a different one.
 *
 * <p>Listeners run synchronously on the thread that calls {@link #set}, in registration order. They
 * stay registered until removed, even if one of them throws; the exception reaches the caller of
 * {@link #set}.
 */
public abstract class ObservableSettings<T> {

  private final List<Consumer<? super T>> listeners = new CopyOnWriteArrayList<>();
  private volatile T current;

  protected ObservableSettings(T initial) {
    this.current = initial;
  }

  public T get() {
    return current;
  }

  public void set(T next) {
    T previous = current;
    current = next;
    if (!Objects.equals(previous, next)) {
      listeners.forEach(listener -> listener.accept(next));
    }
  }

  /** Registers a listener. Keep the reference: removing it needs the same instance. */
  public void addListener(Consumer<? super T> listener) {
    if (listener != null) {
      listeners.add(listener);
    }
  }

  public void removeListener(Consumer<? super T> listener) {
    listeners.remove(listener);
  }
}

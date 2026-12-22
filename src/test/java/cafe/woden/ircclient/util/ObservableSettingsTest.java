package cafe.woden.ircclient.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class ObservableSettingsTest {

  private final TestSettings settings = new TestSettings("initial");
  private final List<String> seen = new ArrayList<>();

  @Test
  void listenersSeeEachNewValueInRegistrationOrder() {
    settings.addListener(value -> seen.add("first:" + value));
    settings.addListener(value -> seen.add("second:" + value));

    settings.set("changed");

    assertEquals("changed", settings.get());
    assertEquals(List.of("first:changed", "second:changed"), seen);
  }

  @Test
  void listenersRunOnTheCallingThreadAfterTheValueIsVisible() {
    List<Thread> threads = new ArrayList<>();
    settings.addListener(
        value -> {
          threads.add(Thread.currentThread());
          seen.add(settings.get());
        });

    settings.set("changed");

    assertSame(Thread.currentThread(), threads.getFirst());
    assertEquals(List.of("changed"), seen);
  }

  @Test
  void anEqualValueIsStoredWithoutNotifying() {
    settings.addListener(seen::add);
    String equalCopy = new String("initial");

    settings.set(equalCopy);

    assertSame(equalCopy, settings.get());
    assertEquals(List.of(), seen);
  }

  @Test
  void aRemovedListenerIsNotCalled() {
    Consumer<String> listener = seen::add;
    settings.addListener(listener);
    settings.removeListener(listener);
    settings.removeListener(listener);

    settings.set("changed");

    assertEquals(List.of(), seen);
  }

  @Test
  void aListenerCanRemoveItselfWhileBeingNotified() {
    settings.addListener(
        new Consumer<>() {
          @Override
          public void accept(String value) {
            seen.add(value);
            settings.removeListener(this);
          }
        });

    settings.set("one");
    settings.set("two");

    assertEquals(List.of("one"), seen);
  }

  @Test
  void aThrowingListenerStaysRegistered() {
    settings.addListener(
        value -> {
          seen.add(value);
          throw new IllegalStateException(value);
        });

    assertThrows(IllegalStateException.class, () -> settings.set("one"));
    assertThrows(IllegalStateException.class, () -> settings.set("two"));

    assertEquals(List.of("one", "two"), seen);
  }

  private static final class TestSettings extends ObservableSettings<String> {
    private TestSettings(String initial) {
      super(initial);
    }
  }
}

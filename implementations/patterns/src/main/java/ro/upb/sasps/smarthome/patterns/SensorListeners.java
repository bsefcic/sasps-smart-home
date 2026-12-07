package ro.upb.sasps.smarthome.patterns;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/** The ordered subscriptions for one sensor. */
final class SensorListeners<L> {
  private final List<L> subscribers = new ArrayList<>();

  void subscribe(L listener) {
    subscribers.add(Objects.requireNonNull(listener, "subscriber"));
  }

  void unsubscribe(L listener) {
    subscribers.remove(listener);
  }

  Stream<L> stream() {
    return subscribers.stream();
  }
}

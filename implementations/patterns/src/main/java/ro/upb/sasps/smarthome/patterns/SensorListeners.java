package ro.upb.sasps.smarthome.patterns;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;

/** The ordered subscriptions for one sensor. */
final class SensorListeners<L> implements Iterable<L> {
  private final List<L> subscribers = new ArrayList<>();

  void subscribe(L listener) {
    subscribers.add(Objects.requireNonNull(listener, "subscriber"));
  }

  void unsubscribe(L listener) {
    subscribers.remove(listener);
  }

  @Override
  public Iterator<L> iterator() {
    return subscribers.iterator();
  }
}

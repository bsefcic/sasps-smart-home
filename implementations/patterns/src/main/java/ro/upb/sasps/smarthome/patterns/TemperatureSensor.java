package ro.upb.sasps.smarthome.patterns;

import java.util.function.DoubleToIntFunction;

/** Publishes each accepted reading, including repeated values. */
final class TemperatureSensor {
  private final String id;
  private final SensorListeners<DoubleToIntFunction> listeners = new SensorListeners<>();

  TemperatureSensor(String id) {
    this.id = id;
  }

  String id() {
    return id;
  }

  void subscribe(DoubleToIntFunction listener) {
    listeners.subscribe(listener);
  }

  int report(double temperature) {
    return listeners.stream().mapToInt(listener -> listener.applyAsInt(temperature)).sum();
  }
}

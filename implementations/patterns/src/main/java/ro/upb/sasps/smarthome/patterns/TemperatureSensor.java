package ro.upb.sasps.smarthome.patterns;

import java.util.Objects;

/** Publishes each accepted reading, including repeated values. */
final class TemperatureSensor {
  private final String id;
  private final SensorListeners<TemperatureListener> listeners = new SensorListeners<>();

  TemperatureSensor(String id) {
    this.id = Objects.requireNonNull(id, "id");
  }

  String id() {
    return id;
  }

  void subscribe(TemperatureListener listener) {
    listeners.subscribe(listener);
  }

  int report(double temperature) {
    int executedCommands = 0;
    for (TemperatureListener listener : listeners) {
      executedCommands += listener.onTemperatureReading(temperature);
    }
    return executedCommands;
  }
}

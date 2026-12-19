package ro.upb.sasps.smarthome.patterns;

import java.util.Objects;

/** Publishes window open/close state transitions to subscribed listeners. */
final class WindowSensor {
  private final String id;
  private final SensorListeners<WindowListener> listeners = new SensorListeners<>();
  private boolean open;

  WindowSensor(String id) {
    this.id = Objects.requireNonNull(id, "id");
  }

  String id() {
    return id;
  }

  void subscribe(WindowListener listener) {
    listeners.subscribe(listener);
  }

  int report(boolean open) {
    if (this.open == open) {
      return 0;
    }
    this.open = open;
    int executedCommands = 0;
    for (WindowListener listener : listeners) {
      executedCommands += listener.onWindowChanged(open);
    }
    return executedCommands;
  }
}

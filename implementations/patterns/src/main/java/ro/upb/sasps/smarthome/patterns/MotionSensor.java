package ro.upb.sasps.smarthome.patterns;

import java.util.Objects;

public final class MotionSensor {
  private final String id;
  private final SensorListeners<MotionListener> listeners = new SensorListeners<>();
  private boolean motion;

  public MotionSensor(String id) {
    this.id = Objects.requireNonNull(id, "id");
  }

  public String id() {
    return id;
  }

  public void subscribe(MotionListener subscriber) {
    listeners.subscribe(subscriber);
  }

  public void unsubscribe(MotionListener subscriber) {
    listeners.unsubscribe(subscriber);
  }

  public void report(boolean motion) {
    boolean started = motion && !this.motion;
    this.motion = motion;
    if (started) {
      for (MotionListener listener : listeners) {
        listener.onMotionDetected(id);
      }
    }
  }
}

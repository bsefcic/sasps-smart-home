package ro.upb.sasps.smarthome.patterns;

import java.util.Objects;

public final class MotionLightAutomation implements MotionListener {
  private static final String SOURCE_ID = "motion-light";

  private final Light light;
  private final AutomationMediator mediator;

  public MotionLightAutomation(Light light) {
    this(light, new AutomationMediator());
  }

  MotionLightAutomation(Light light, AutomationMediator mediator) {
    this.light = Objects.requireNonNull(light, "light");
    this.mediator = Objects.requireNonNull(mediator, "mediator");
  }

  @Override
  public void onMotionDetected(String sensorId) {
    mediator.submit(
        light.id(),
        SOURCE_ID,
        AutomationPriority.AUTOMATION,
        new SetLightPowerCommand(light, true));
  }
}

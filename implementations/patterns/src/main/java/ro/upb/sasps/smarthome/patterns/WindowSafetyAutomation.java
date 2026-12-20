package ro.upb.sasps.smarthome.patterns;

import java.util.Objects;

/**
 * Safety automation triggered by an open window: activates a {@link AutomationPriority#SAFETY}
 * constraint on the thermostat and sets a frost-protection target until the window closes.
 */
final class WindowSafetyAutomation implements WindowListener {
  static final double SAFETY_TEMPERATURE = 10.0;
  private static final String SOURCE_ID = "window-safety";

  private final Thermostat thermostat;
  private final AutomationMediator mediator;

  WindowSafetyAutomation(Thermostat thermostat, AutomationMediator mediator) {
    this.thermostat = Objects.requireNonNull(thermostat, "thermostat");
    this.mediator = Objects.requireNonNull(mediator, "mediator");
  }

  @Override
  public int onWindowChanged(boolean open) {
    if (open) {
      mediator.activateConstraint(thermostat.id(), SOURCE_ID, AutomationPriority.SAFETY);
      return mediator.submit(
              thermostat.id(),
              SOURCE_ID,
              AutomationPriority.SAFETY,
              new SetTargetTemperatureCommand(thermostat, SAFETY_TEMPERATURE))
          ? 1
          : 0;
    }
    mediator.releaseConstraint(thermostat.id(), SOURCE_ID);
    return 0;
  }
}

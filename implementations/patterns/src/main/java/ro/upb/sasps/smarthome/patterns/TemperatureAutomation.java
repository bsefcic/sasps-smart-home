package ro.upb.sasps.smarthome.patterns;

import java.util.Objects;
import java.util.OptionalDouble;
import ro.upb.sasps.smarthome.contracts.TemperatureMode;

final class TemperatureAutomation implements TemperatureListener {
  @FunctionalInterface
  private interface TemperaturePolicy {
    OptionalDouble targetFor(double temperature);
  }

  private static final String SOURCE_ID = "temperature-policy";
  private static final TemperaturePolicy COMFORT =
      temperature -> temperature < 21.0 ? OptionalDouble.of(22.0) : OptionalDouble.empty();
  private static final TemperaturePolicy ECO =
      temperature -> temperature < 17.0 ? OptionalDouble.of(18.0) : OptionalDouble.empty();

  private final Thermostat thermostat;
  private final AutomationMediator mediator;
  private TemperaturePolicy policy = COMFORT;

  TemperatureAutomation(Thermostat thermostat, AutomationMediator mediator) {
    this.thermostat = Objects.requireNonNull(thermostat, "thermostat");
    this.mediator = Objects.requireNonNull(mediator, "mediator");
  }

  void selectMode(TemperatureMode mode) {
    policy =
        switch (mode) {
          case COMFORT -> COMFORT;
          case ECO -> ECO;
        };
  }

  @Override
  public int onTemperatureReading(double temperature) {
    OptionalDouble target = policy.targetFor(temperature);
    if (target.isEmpty()) {
      return 0;
    }
    boolean executed =
        mediator.submit(
            thermostat.id(),
            SOURCE_ID,
            AutomationPriority.AUTOMATION,
            new SetTargetTemperatureCommand(thermostat, target.getAsDouble()));
    return executed ? 1 : 0;
  }
}

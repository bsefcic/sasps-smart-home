package ro.upb.sasps.smarthome.patterns;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import ro.upb.sasps.smarthome.simulators.VendorALight;
import ro.upb.sasps.smarthome.simulators.VendorAThermostat;

class AutomationMediatorTest {
  @Test
  void higherPriorityConstraintSuppressesLowerPriorityAutomationUntilReleased() {
    AutomationMediator mediator = new AutomationMediator();
    Light light = new VendorALightAdapter(new VendorALight("living-light"));
    Thermostat thermostat =
        new VendorAThermostatAdapter(new VendorAThermostat("living-thermostat"));

    QuietModeRestriction quietMode = new QuietModeRestriction(light.id(), mediator);
    MotionLightAutomation motion = new MotionLightAutomation(light, mediator);
    WindowSafetyAutomation windowSafety = new WindowSafetyAutomation(thermostat, mediator);
    TemperatureAutomation temperature = new TemperatureAutomation(thermostat, mediator);

    quietMode.setEnabled(true);
    motion.onMotionDetected("living-motion");
    assertFalse(light.isOn());

    // Quiet mode on living-light does not affect living-thermostat.
    assertEquals(1, temperature.onTemperatureReading(16.0));
    assertEquals(22.0, thermostat.targetTemperature());

    // Window safety overrides temperature automation until released.
    assertEquals(1, windowSafety.onWindowChanged(true));
    assertEquals(10.0, thermostat.targetTemperature());
    assertEquals(0, temperature.onTemperatureReading(16.0));
    assertEquals(10.0, thermostat.targetTemperature());

    // Releasing constraints restores normal automation behavior.
    assertEquals(0, windowSafety.onWindowChanged(false));
    assertEquals(1, temperature.onTemperatureReading(16.0));
    assertEquals(22.0, thermostat.targetTemperature());

    quietMode.setEnabled(false);
    motion.onMotionDetected("living-motion");
    assertTrue(light.isOn());
  }

  @Test
  void constraintDoesNotBlockItsOwnSourceOrEqualPriorityPeers() {
    AutomationMediator mediator = new AutomationMediator();
    int[] runs = {0};

    mediator.activateConstraint("d1", "source-a", AutomationPriority.RESTRICTION);
    assertTrue(mediator.submit("d1", "source-a", AutomationPriority.RESTRICTION, () -> runs[0]++));
    assertTrue(mediator.submit("d1", "source-b", AutomationPriority.RESTRICTION, () -> runs[0]++));
    assertFalse(mediator.submit("d1", "source-c", AutomationPriority.AUTOMATION, () -> runs[0]++));
    assertTrue(mediator.submit("d1", "source-d", AutomationPriority.SAFETY, () -> runs[0]++));
    assertEquals(3, runs[0]);

    mediator.releaseConstraint("d1", "source-a");
    assertTrue(mediator.submit("d1", "source-c", AutomationPriority.AUTOMATION, () -> runs[0]++));
    assertEquals(4, runs[0]);
  }
}

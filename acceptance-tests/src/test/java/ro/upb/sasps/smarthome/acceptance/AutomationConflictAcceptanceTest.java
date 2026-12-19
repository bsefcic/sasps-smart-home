package ro.upb.sasps.smarthome.acceptance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.function.Supplier;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import ro.upb.sasps.smarthome.contracts.CommandResult;
import ro.upb.sasps.smarthome.contracts.HomeSnapshot;
import ro.upb.sasps.smarthome.contracts.LightSnapshot;
import ro.upb.sasps.smarthome.contracts.SmartHome;
import ro.upb.sasps.smarthome.contracts.TemperatureMode;
import ro.upb.sasps.smarthome.contracts.TemperatureReading;
import ro.upb.sasps.smarthome.contracts.TemperatureResult;
import ro.upb.sasps.smarthome.contracts.ThermostatSnapshot;
import ro.upb.sasps.smarthome.contracts.WindowReading;
import ro.upb.sasps.smarthome.contracts.WindowResult;

class AutomationConflictAcceptanceTest {
  private static final String IMPLEMENTATIONS =
      "ro.upb.sasps.smarthome.acceptance.HomeAcceptanceTest#implementations";

  @ParameterizedTest(name = "{0}: open window suppresses comfort/eco heating until closed")
  @MethodSource(IMPLEMENTATIONS)
  void windowSafetyOverridesTemperatureAutomationUntilClosed(
      String variant, Supplier<SmartHome> factory) {
    SmartHome home = factory.get();

    // Open window sets frost protection (10.0) and activates SAFETY constraint.
    assertEquals(
        WindowResult.success(1), home.reportWindow(new WindowReading("living-window", true)));
    assertEquals(snapshot(false, 10.0), home.getSnapshot());

    // Repeated open reading does not run another command.
    assertEquals(
        WindowResult.success(0), home.reportWindow(new WindowReading("living-window", true)));
    assertEquals(snapshot(false, 10.0), home.getSnapshot());

    // Both COMFORT and ECO readings are suppressed while the window is open.
    assertEquals(
        TemperatureResult.success(0),
        home.reportTemperature(new TemperatureReading("living-temperature", 16.0)));
    assertEquals(snapshot(false, 10.0), home.getSnapshot());

    home.selectTemperatureMode(TemperatureMode.ECO);
    assertEquals(
        TemperatureResult.success(0),
        home.reportTemperature(new TemperatureReading("living-temperature", 16.0)));
    assertEquals(snapshot(false, 10.0), home.getSnapshot());

    // Unknown window sensor leaves state and constraints intact.
    assertEquals(
        WindowResult.failure(CommandResult.unknownDevice("missing")),
        home.reportWindow(new WindowReading("missing", false)));
    assertEquals(
        TemperatureResult.success(0),
        home.reportTemperature(new TemperatureReading("living-temperature", 16.0)));
    assertEquals(snapshot(false, 10.0), home.getSnapshot());

    // Closing window lifts SAFETY constraint; ECO regulates again.
    assertEquals(
        WindowResult.success(0), home.reportWindow(new WindowReading("living-window", false)));
    assertEquals(
        TemperatureResult.success(1),
        home.reportTemperature(new TemperatureReading("living-temperature", 16.0)));
    assertEquals(snapshot(false, 18.0), home.getSnapshot());

    // Switching to COMFORT regulates to 22.0.
    home.selectTemperatureMode(TemperatureMode.COMFORT);
    assertEquals(
        TemperatureResult.success(1),
        home.reportTemperature(new TemperatureReading("living-temperature", 16.0)));
    assertEquals(snapshot(false, 22.0), home.getSnapshot());
  }

  @ParameterizedTest(name = "{0}: quiet mode suppresses motion light automation until disabled")
  @MethodSource(IMPLEMENTATIONS)
  void quietModeSuppressesMotionLightUntilDisabled(String variant, Supplier<SmartHome> factory) {
    SmartHome home = factory.get();
    home.selectQuietMode(true);

    // Motion transition is accepted but suppressed by RESTRICTION on living-light.
    assertEquals(CommandResult.success(), home.reportMotion("living-motion", true));
    assertEquals(snapshot(false, 20.0), home.getSnapshot());
    assertFalse(((LightSnapshot) home.getSnapshot().devices().get(1)).power());

    // Temperature automation on living-thermostat is unaffected by quiet mode on living-light.
    assertEquals(
        TemperatureResult.success(1),
        home.reportTemperature(new TemperatureReading("living-temperature", 16.0)));
    assertEquals(snapshot(false, 22.0), home.getSnapshot());

    // Disabling quiet mode restores motion automation on the next false -> true transition.
    assertEquals(CommandResult.success(), home.reportMotion("living-motion", false));
    home.selectQuietMode(false);
    assertEquals(CommandResult.success(), home.reportMotion("living-motion", true));
    assertTrue(((LightSnapshot) home.getSnapshot().devices().get(1)).power());
    assertEquals(snapshot(true, 22.0), home.getSnapshot());
  }

  @ParameterizedTest(name = "{0}: constraints stay isolated per home instance")
  @MethodSource(IMPLEMENTATIONS)
  void isolatesConstraintsAcrossHomeInstances(String variant, Supplier<SmartHome> factory) {
    SmartHome first = factory.get();
    SmartHome second = factory.get();

    first.reportWindow(new WindowReading("living-window", true));
    first.selectQuietMode(true);

    assertEquals(
        TemperatureResult.success(1),
        second.reportTemperature(new TemperatureReading("living-temperature", 16.0)));
    assertEquals(CommandResult.success(), second.reportMotion("living-motion", true));
    assertEquals(snapshot(true, 22.0), second.getSnapshot());

    assertEquals(
        TemperatureResult.success(0),
        first.reportTemperature(new TemperatureReading("living-temperature", 16.0)));
    assertEquals(CommandResult.success(), first.reportMotion("living-motion", true));
    assertEquals(snapshot(false, 10.0), first.getSnapshot());
  }

  private static HomeSnapshot snapshot(boolean light, double living) {
    return new HomeSnapshot(
        List.of(
            new ThermostatSnapshot("bedroom-thermostat", 20.0),
            new LightSnapshot("living-light", light),
            new ThermostatSnapshot("living-thermostat", living)));
  }
}

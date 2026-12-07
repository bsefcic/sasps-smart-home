package ro.upb.sasps.smarthome.acceptance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.function.Supplier;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import ro.upb.sasps.smarthome.contracts.CommandResult;
import ro.upb.sasps.smarthome.contracts.HomeSnapshot;
import ro.upb.sasps.smarthome.contracts.LightSnapshot;
import ro.upb.sasps.smarthome.contracts.SetTargetTemperature;
import ro.upb.sasps.smarthome.contracts.SmartHome;
import ro.upb.sasps.smarthome.contracts.TemperatureMode;
import ro.upb.sasps.smarthome.contracts.TemperatureReading;
import ro.upb.sasps.smarthome.contracts.TemperatureResult;
import ro.upb.sasps.smarthome.contracts.ThermostatSnapshot;

class TemperatureAcceptanceTest {
  private static final String IMPLEMENTATIONS =
      "ro.upb.sasps.smarthome.acceptance.HomeAcceptanceTest#implementations";

  @ParameterizedTest(name = "{0}: mode changes, thresholds and repeated readings")
  @MethodSource(IMPLEMENTATIONS)
  void appliesTheSelectedMode(String variant, Supplier<SmartHome> factory) {
    SmartHome home = factory.get();
    assertReading(home, 21.0, 0, 20.0);
    assertReading(home, 21.1, 0, 20.0);
    assertReading(home, 20.9, 1, 22.0);
    assertReading(home, 16.0, 1, 22.0);

    home.selectTemperatureMode(TemperatureMode.ECO);
    assertEquals(snapshot(20.0, 22.0), home.getSnapshot());
    assertReading(home, 16.0, 1, 18.0);
    assertReading(home, 16.0, 1, 18.0);
    assertReading(home, 16.9, 1, 18.0);
    assertReading(home, 17.0, 0, 18.0);
    assertReading(home, 17.1, 0, 18.0);

    home.selectTemperatureMode(TemperatureMode.COMFORT);
    assertEquals(snapshot(20.0, 18.0), home.getSnapshot());
    assertReading(home, 16.0, 1, 22.0);
  }

  @ParameterizedTest(name = "{0}: mode is per home and rejected readings preserve it")
  @MethodSource(IMPLEMENTATIONS)
  void isolatesModesAndKeepsManualTargets(String variant, Supplier<SmartHome> factory) {
    SmartHome home = factory.get();
    home.selectTemperatureMode(TemperatureMode.ECO);
    assertEquals(
        CommandResult.success(), home.execute(new SetTargetTemperature("living-thermostat", 24.0)));
    assertEquals(
        new TemperatureResult(CommandResult.unknownDevice("missing"), 0),
        home.reportTemperature(new TemperatureReading("missing", 16.0)));
    assertThrows(
        IllegalArgumentException.class,
        () -> home.reportTemperature(new TemperatureReading("living-temperature", 16.25)));
    assertEquals(snapshot(20.0, 24.0), home.getSnapshot());

    assertReading(home, 17.0, 0, 24.0);
    assertReading(factory.get(), 16.0, 1, 22.0);
    assertReading(home, 16.0, 1, 18.0);
  }

  private static void assertReading(SmartHome home, double temperature, int count, double target) {
    assertEquals(
        TemperatureResult.success(count),
        home.reportTemperature(new TemperatureReading("living-temperature", temperature)));
    assertEquals(snapshot(20.0, target), home.getSnapshot());
  }

  private static HomeSnapshot snapshot(double bedroom, double living) {
    return new HomeSnapshot(
        List.of(
            new ThermostatSnapshot("bedroom-thermostat", bedroom),
            new LightSnapshot("living-light", false),
            new ThermostatSnapshot("living-thermostat", living)));
  }
}

package ro.upb.sasps.smarthome.server;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import ro.upb.sasps.smarthome.contracts.SmartHome;
import ro.upb.sasps.smarthome.contracts.TemperatureMode;
import ro.upb.sasps.smarthome.contracts.TemperatureReading;
import ro.upb.sasps.smarthome.contracts.TemperatureResult;
import ro.upb.sasps.smarthome.contracts.ThermostatSnapshot;
import ro.upb.sasps.smarthome.contracts.WindowReading;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class FinalCoreTest {
  @Autowired SmartHome home;

  private void target(double expected) {
    assertEquals(
        new ThermostatSnapshot("living-thermostat", expected),
        home.getSnapshot().devices().stream()
            .filter(d -> d.id().equals("living-thermostat"))
            .findFirst()
            .orElseThrow());
  }

  private void read(double value, int count, double expected) {
    var others =
        home.getSnapshot().devices().stream()
            .filter(d -> !d.id().equals("living-thermostat"))
            .toList();
    assertEquals(
        TemperatureResult.success(count),
        home.reportTemperature(new TemperatureReading("living-temperature", value)));
    target(expected);
    assertEquals(
        others,
        home.getSnapshot().devices().stream()
            .filter(d -> !d.id().equals("living-thermostat"))
            .toList());
  }

  @Test
  void thresholdAndRepeats() {
    home.selectTemperatureMode(TemperatureMode.valueOf("NIGHT"));
    target(20);
    read(19, 0, 20);
    read(18.9, 1, 19.5);
    read(18.9, 1, 19.5);
    read(35, 0, 19.5);
  }

  @Test
  void safetyAndResume() {
    home.reportWindow(new WindowReading("living-window", true));
    home.selectTemperatureMode(TemperatureMode.valueOf("NIGHT"));
    read(5, 0, 10);
    home.reportWindow(new WindowReading("living-window", false));
    target(10);
    read(15, 1, 19.5);
  }

  @Test
  void switching() {
    read(16, 1, 22);
    home.selectTemperatureMode(TemperatureMode.valueOf("NIGHT"));
    read(19.1, 0, 22);
    read(16, 1, 19.5);
    home.selectTemperatureMode(TemperatureMode.ECO);
    read(16, 1, 18);
    home.selectTemperatureMode(TemperatureMode.COMFORT);
    read(20, 1, 22);
  }
}

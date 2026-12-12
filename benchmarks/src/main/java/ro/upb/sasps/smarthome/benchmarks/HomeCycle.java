package ro.upb.sasps.smarthome.benchmarks;

import java.util.List;
import java.util.Map;
import ro.upb.sasps.smarthome.contracts.CommandResult;
import ro.upb.sasps.smarthome.contracts.NestedSceneRequest;
import ro.upb.sasps.smarthome.contracts.SceneReference;
import ro.upb.sasps.smarthome.contracts.SceneResult;
import ro.upb.sasps.smarthome.contracts.SetLightPower;
import ro.upb.sasps.smarthome.contracts.SetTargetTemperature;
import ro.upb.sasps.smarthome.contracts.SmartHome;
import ro.upb.sasps.smarthome.contracts.TemperatureMode;
import ro.upb.sasps.smarthome.contracts.TemperatureReading;
import ro.upb.sasps.smarthome.contracts.TemperatureResult;

/**
 * Sprint 2 workload: one step is a cycle of nine operations that covers Vendor B control, the
 * motion automation, both temperature policies and a nested scene. The last operation, a nested
 * scene three levels deep, restores the initial state, so every cycle starts from the same state.
 *
 * <p>The operations are defined once, in {@link #operation}: the timed loop and the step-by-step
 * check before timing run exactly the same sequence.
 */
public final class HomeCycle implements Workload {

  static final String MOTION_SENSOR_ID = "living-motion";
  static final String TEMPERATURE_SENSOR_ID = "living-temperature";
  static final double BEDROOM_TARGET = 22.1;
  static final double COLD_READING = 16.0;
  static final double WARM_READING = 21.0;

  /** What each operation does, in execution order; also used in error messages. */
  static final List<String> OPERATIONS =
      List.of(
          "execute(SetTargetTemperature(bedroom-thermostat, 22.1)) [Vendor B]",
          "reportMotion(living-motion, true) [turns the light on]",
          "reportMotion(living-motion, false) [re-arms the sensor, light stays on]",
          "selectTemperatureMode(ECO)",
          "reportTemperature(living-temperature, 16.0) [eco: target 18.0, 1 command]",
          "selectTemperatureMode(COMFORT)",
          "reportTemperature(living-temperature, 16.0) [comfort: target 22.0, 1 command]",
          "reportTemperature(living-temperature, 21.0) [comfort: target kept, 0 commands]",
          "executeNestedScene(reset-home) [3 levels, 3 commands: light off, both targets 20.0]");

  // Expected state after each operation, checked before timing.
  private static final boolean[] LIGHT_AFTER = {
    false, true, true, true, true, true, true, true, false
  };
  private static final double[] LIVING_AFTER = {20, 20, 20, 20, 18, 18, 22, 22, 20};
  private static final double[] BEDROOM_AFTER = {
    22.1, 22.1, 22.1, 22.1, 22.1, 22.1, 22.1, 22.1, 20
  };

  private final SetTargetTemperature bedroomTarget =
      new SetTargetTemperature(HomeChecks.BEDROOM_THERMOSTAT_ID, BEDROOM_TARGET);
  private final TemperatureReading coldReading =
      new TemperatureReading(TEMPERATURE_SENSOR_ID, COLD_READING);
  private final TemperatureReading warmReading =
      new TemperatureReading(TEMPERATURE_SENSOR_ID, WARM_READING);
  private final NestedSceneRequest resetHome =
      new NestedSceneRequest(
          "reset-home",
          List.of(new SceneReference("devices")),
          Map.of(
              "devices",
              List.of(
                  new SceneReference("light-off"),
                  new SetTargetTemperature(
                      HomeChecks.THERMOSTAT_ID, HomeChecks.INITIAL_TEMPERATURE),
                  new SetTargetTemperature(
                      HomeChecks.BEDROOM_THERMOSTAT_ID, HomeChecks.INITIAL_TEMPERATURE)),
              "light-off",
              List.of(new SetLightPower(HomeChecks.LIGHT_ID, false))));

  @Override
  public String name() {
    return "cycle";
  }

  @Override
  public String description() {
    return "cycle of "
        + OPERATIONS.size()
        + " operations: "
        + String.join("; ", OPERATIONS)
        + "; final state: initial state";
  }

  @Override
  public String stepUnit() {
    return "cycle";
  }

  @Override
  public int runSteps(SmartHome home, int steps) {
    int failures = 0;
    for (int i = 0; i < steps; i++) {
      for (int op = 0; op < OPERATIONS.size(); op++) {
        failures += operation(home, op);
      }
    }
    return failures;
  }

  @Override
  public void verifyFinal(String engine, SmartHome home) {
    HomeChecks.requireInitialState(engine, home);
  }

  /** Runs one cycle operation by operation and checks each result and the state after it. */
  @Override
  public void verifyShortRun(String engine, SmartHome home) {
    for (int op = 0; op < OPERATIONS.size(); op++) {
      String when = "after operation " + (op + 1) + " (" + OPERATIONS.get(op) + ")";
      if (operation(home, op) != 0) {
        throw new IllegalStateException(engine + " " + name() + ": unexpected result " + when);
      }
      HomeChecks.requireLight(engine, when, home, LIGHT_AFTER[op]);
      HomeChecks.requireTemperature(engine, when, home, HomeChecks.THERMOSTAT_ID, LIVING_AFTER[op]);
      HomeChecks.requireTemperature(
          engine, when, home, HomeChecks.BEDROOM_THERMOSTAT_ID, BEDROOM_AFTER[op]);
    }
    verifyFinal(engine, home);
  }

  /** Runs operation {@code op}; returns 0 if its result is the expected one, 1 otherwise. */
  private int operation(SmartHome home, int op) {
    return switch (op) {
      case 0 -> checkOp(home.execute(bedroomTarget));
      case 1 -> checkOp(home.reportMotion(MOTION_SENSOR_ID, true));
      case 2 -> checkOp(home.reportMotion(MOTION_SENSOR_ID, false));
      case 3 -> {
        home.selectTemperatureMode(TemperatureMode.ECO);
        yield 0;
      }
      case 4 -> checkOp(home.reportTemperature(coldReading), 1);
      case 5 -> {
        home.selectTemperatureMode(TemperatureMode.COMFORT);
        yield 0;
      }
      case 6 -> checkOp(home.reportTemperature(coldReading), 1);
      case 7 -> checkOp(home.reportTemperature(warmReading), 0);
      case 8 -> checkOp(home.executeNestedScene(resetHome), 3);
      default -> throw new IllegalArgumentException("no operation " + op);
    };
  }

  private static int checkOp(CommandResult result) {
    return result.ok() ? 0 : 1;
  }

  private static int checkOp(TemperatureResult result, int expectedCommands) {
    return result.result().ok() && result.executedCommands() == expectedCommands ? 0 : 1;
  }

  private static int checkOp(SceneResult result, int expectedCommands) {
    return result.result().ok() && result.executedCommands() == expectedCommands ? 0 : 1;
  }
}

package ro.upb.sasps.smarthome.benchmarks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import ro.upb.sasps.smarthome.baseline.BaselineHome;
import ro.upb.sasps.smarthome.contracts.SetLightPower;
import ro.upb.sasps.smarthome.contracts.SmartHome;
import ro.upb.sasps.smarthome.patterns.PatternsHome;

class HomeCycleTest {

  static Stream<Arguments> engines() {
    return Stream.of(
        Arguments.of("baseline", (Supplier<SmartHome>) BaselineHome::new),
        Arguments.of("patterns", (Supplier<SmartHome>) PatternsHome::new));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("engines")
  void everyOperationGivesTheExpectedResultAndState(String engine, Supplier<SmartHome> factory) {
    HomeCycle cycle = new HomeCycle();
    SmartHome home = factory.get();

    cycle.verifyShortRun(engine, home);
    // Run a second time to prove motion sensor was re-armed and scene was reset
    cycle.verifyShortRun(engine, home);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("engines")
  void repeatedCyclesSucceedAndEndInTheInitialState(String engine, Supplier<SmartHome> factory) {
    HomeCycle cycle = new HomeCycle();
    SmartHome home = factory.get();

    assertEquals(0, cycle.runSteps(home, 3));
    cycle.verifyFinal(engine, home);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("engines")
  void theCheckFailsWhenAnOperationDoesNotHaveItsEffect(
      String engine, Supplier<SmartHome> factory) {
    HomeCycle cycle = new HomeCycle();
    SmartHome home = factory.get();
    // Motion already started: the cycle's first motion reading is no longer a start, so the light
    // stays off and the check after operation 2 must fail.
    home.reportMotion(HomeCycle.MOTION_SENSOR_ID, true);
    home.execute(new SetLightPower(HomeChecks.LIGHT_ID, false));

    assertThrows(IllegalStateException.class, () -> cycle.verifyShortRun(engine, home));
  }
}

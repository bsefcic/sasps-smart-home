package ro.upb.sasps.smarthome.benchmarks;

import ro.upb.sasps.smarthome.contracts.SmartHome;

/**
 * A positive benchmark scenario: every step must succeed. Steps are prebuilt, and an even number of
 * steps always ends in the same, verifiable state.
 *
 * <p>The timed loop lives in each implementation on purpose: a single loop shared by all workloads
 * would make its inner call site megamorphic and add the same dispatch overhead to every step. With
 * one loop per workload, the engine call inside it only ever sees the engine types.
 */
public interface Workload {

  /** Short identifier used in the JSON and on the console, e.g. "light-toggle". */
  String name();

  /** What the workload does, recorded in the JSON. */
  String description();

  /** What one step is, e.g. "command" or "scene"; the per-step time refers to this unit. */
  String stepUnit();

  /**
   * Timed section: runs {@code steps} steps on {@code home} and returns how many results were not
   * the expected ones. Must not print, allocate per step, or throw on an unexpected result.
   */
  int runSteps(SmartHome home, int steps);

  /** Called after the timer stops; throws if the final state is not the expected one. */
  void verifyFinal(String engine, SmartHome home);

  /**
   * Called before any timing, on a fresh instance: runs a short sequence and throws if a result or
   * the resulting state differs from the expected one. The default runs two steps and checks the
   * final state; workloads with several kinds of operation check each one.
   */
  default void verifyShortRun(String engine, SmartHome home) {
    int failures = runSteps(home, 2);
    if (failures != 0) {
      throw new IllegalStateException(
          engine + " " + name() + ": " + failures + " of 2 checked steps failed");
    }
    verifyFinal(engine, home);
  }
}

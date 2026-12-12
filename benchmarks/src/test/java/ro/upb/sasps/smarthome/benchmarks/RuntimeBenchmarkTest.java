package ro.upb.sasps.smarthome.benchmarks;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class RuntimeBenchmarkTest {

  private static final RuntimeBenchmark.Config TINY = new RuntimeBenchmark.Config(2, 2, 4);

  @Test
  void runsEveryDefaultWorkloadOnBothEngines() {
    RuntimeBenchmark.Result result =
        new RuntimeBenchmark(
                TINY, RuntimeBenchmark.defaultEngines(), RuntimeBenchmark.defaultWorkloads())
            .runBenchmarks();

    assertEquals(
        List.of("light-toggle", "thermostat", "scene", "cycle"),
        List.copyOf(result.workloads().keySet()));
    for (RuntimeBenchmark.WorkloadResult workload : result.workloads().values()) {
      assertEquals(List.of("baseline", "patterns"), List.copyOf(workload.engines().keySet()));
      assertEquals(List.of("baseline", "patterns"), workload.rounds().get(0).order());
      assertEquals(List.of("patterns", "baseline"), workload.rounds().get(1).order());
      workload
          .engines()
          .values()
          .forEach(summary -> assertEquals(TINY.rounds(), summary.rawMs().size()));
    }
  }
}

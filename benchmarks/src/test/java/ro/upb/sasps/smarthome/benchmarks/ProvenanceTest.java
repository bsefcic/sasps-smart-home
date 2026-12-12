package ro.upb.sasps.smarthome.benchmarks;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class ProvenanceTest {

  private static final String SHA = "e088b4affadfc2b7f4ea87e6b28927f264282615";

  @Test
  void reproduceCommandsCheckOutTheCommitBuildAndRepeatTheSameRun() {
    assertEquals(
        List.of(
            "git checkout " + SHA,
            "./mvnw clean verify",
            "java -jar benchmarks/target/smart-home-benchmarks.jar runtime"),
        Provenance.reproduceCommands(SHA, List.of("runtime")));
  }

  @Test
  void reproduceCommandsSkipTheCheckoutWhenTheCommitIsUnknown() {
    assertEquals(
        List.of("./mvnw clean verify", "java -jar benchmarks/target/smart-home-benchmarks.jar"),
        Provenance.reproduceCommands("unknown", List.of()));
  }
}

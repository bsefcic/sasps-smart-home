package ro.upb.sasps.smarthome.benchmarks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DiffCounterTest {

  private static final String BASE = "implementations/baseline/src/main/java/demo/";
  private static final String PAT = "implementations/patterns/src/main/java/demo/";
  private static final String SHARED = "shared/contracts/src/main/java/demo/";

  /** Fixed {@code git diff -z --name-status} output: modified, added, renamed, deleted. */
  private static final String NAME_STATUS =
      String.join(
          "\0",
          "M",
          BASE + "Home.java",
          "A",
          PAT + "Policy.java",
          "R087",
          PAT + "Old.java",
          PAT + "New.java",
          "D",
          SHARED + "Gone.java",
          "");

  /** Matching {@code git diff -z --numstat} output; a rename has an empty path field. */
  private static final String NUMSTAT =
      String.join(
          "\0",
          "41\t5\t" + BASE + "Home.java",
          "42\t0\t" + PAT + "Policy.java",
          "3\t1\t",
          PAT + "Old.java",
          PAT + "New.java",
          "0\t12\t" + SHARED + "Gone.java",
          "");

  @Test
  void countsFilesAndLinesPerCategory() {
    List<DiffCounter.FileChange> files =
        DiffCounter.parse(NAME_STATUS, NUMSTAT, Map.of(SHARED + "Fresh.java", 7L));

    assertEquals(
        Map.of(
            "baseline", new DiffCounter.CategoryDiff(1, 0, 0, 41, 5),
            "patterns", new DiffCounter.CategoryDiff(1, 1, 0, 45, 1),
            "shared", new DiffCounter.CategoryDiff(0, 1, 1, 7, 12)),
        DiffCounter.summarize(files));
  }

  @Test
  void namesReportFilesAfterTheCommitOrCurrent() {
    assertEquals("diff_current", DiffCounter.fileName("working tree", null));
    assertEquals(
        "diff_e088b4a_s2-05-regleaza-temperatura-in-modurile-confort-si-eco",
        DiffCounter.fileName(
            "e088b4affadfc2b7f4ea87e6b28927f264282615",
            "[S2-05] Reglează temperatura în modurile Confort și Eco [Strategy] (#31)"));
    assertEquals("diff_5e8ab38", DiffCounter.fileName("5e8ab38806f1", "!!!"));
  }

  @Test
  void countsLinesLikeGit() {
    assertEquals(0, DiffCounter.countLines(""));
    assertEquals(2, DiffCounter.countLines("a\nb\n"));
    assertEquals(2, DiffCounter.countLines("a\nb"));
  }

  @Test
  void keepsOnlyLocSourceFiles() {
    assertTrue(DiffCounter.isSource(BASE + "Home.java"));
    assertTrue(DiffCounter.isSource(SHARED + "Gone.java"));
    assertFalse(DiffCounter.isSource("implementations/baseline/src/test/java/demo/HomeTest.java"));
    assertFalse(DiffCounter.isSource("server/src/main/java/demo/Api.java"));
    assertFalse(DiffCounter.isSource("shared/contracts/pom.xml"));
  }

  @Test
  void measuresLocAndComplexityPerCategory() throws IOException {
    Map<String, String> sources =
        Map.of(
            BASE + "Home.java",
            "class Home {\n  // comment\n  int f(int a) {\n    return a > 0 ? 1 : 0;\n  }\n}\n",
            PAT + "Policy.java",
            "class Policy {\n  void g() {}\n}\n");

    Map<String, DiffCounter.SourceMetrics> metrics = new DiffCounter(Path.of(".")).metrics(sources);

    assertEquals(new DiffCounter.SourceMetrics(5, 1, 2.0, 2), metrics.get("baseline"));
    assertEquals(new DiffCounter.SourceMetrics(3, 1, 1.0, 1), metrics.get("patterns"));
    assertEquals(new DiffCounter.SourceMetrics(0, 0, 0, 0), metrics.get("shared"));
  }
}

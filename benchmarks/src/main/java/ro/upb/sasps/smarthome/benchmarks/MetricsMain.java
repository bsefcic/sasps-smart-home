package ro.upb.sasps.smarthome.benchmarks;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Entry point: {@code java -jar benchmarks/target/smart-home-benchmarks.jar
 * [loc|complexity|runtime|diff [<commit>]] [--root <repo>]}. Without a mode, runs loc, complexity
 * and runtime in that order. Writes one JSON report per mode to {@code
 * <repo>/benchmarks/output/results_DDMMYY_HHMMSS/}.
 */
public final class MetricsMain {

  static final String USAGE =
      "Usage: java -jar benchmarks/target/smart-home-benchmarks.jar"
          + " [loc|complexity|runtime|diff [<commit>]] [--root <repo>]"
          + System.lineSeparator()
          + "  Without a mode, runs loc, complexity and runtime into the same results folder."
          + System.lineSeparator()
          + "  diff <commit> compares the commit with its first parent; diff alone compares the"
          + " working tree (uncommitted and untracked files included) with its merge base with"
          + " main.";

  static final List<String> MODES = List.of("loc", "complexity", "runtime", "diff");

  /** Modes run when none is given; diff needs an explicit request. */
  static final List<String> DEFAULT_MODES = List.of("loc", "complexity", "runtime");

  /** Run folder name in local time, e.g. results_141126_093005 for 14 Nov 2026, 09:30:05. */
  static final DateTimeFormatter RUN_FOLDER =
      DateTimeFormatter.ofPattern("'results_'ddMMyy_HHmmss");

  /** Top-level JSON document. */
  public record Report(String mode, Provenance provenance, Object results) {}

  private MetricsMain() {}

  public static void main(String[] args) {
    int exitCode = run(args, System.out, System.err);
    if (exitCode != 0) {
      System.exit(exitCode);
    }
  }

  static int run(String[] args, PrintStream out, PrintStream err) {
    List<String> remaining = List.of(args);
    Path root = Path.of(".");
    int rootIndex = remaining.indexOf("--root");
    if (rootIndex >= 0) {
      if (rootIndex != remaining.size() - 2) {
        err.println(USAGE);
        return 2;
      }
      root = Path.of(remaining.get(rootIndex + 1));
      remaining = remaining.subList(0, rootIndex);
    }
    String diffCommit = null;
    if (remaining.size() == 2 && "diff".equals(remaining.get(0))) {
      diffCommit = remaining.get(1);
      remaining = remaining.subList(0, 1);
    }
    if (remaining.size() > 1) {
      err.println(USAGE);
      return 2;
    }
    List<String> modes = remaining.isEmpty() ? DEFAULT_MODES : remaining;
    if (!MODES.contains(modes.get(0))) {
      err.println("Unknown mode: " + modes.get(0));
      err.println(USAGE);
      return 2;
    }
    root = root.toAbsolutePath().normalize();
    if (!Files.isRegularFile(root.resolve("pom.xml"))
        || !Files.isDirectory(root.resolve("implementations"))) {
      err.println("Not the repository root: " + root);
      err.println("Run from the repository root or pass --root <repo>.");
      return 2;
    }

    LocalDateTime started = LocalDateTime.now();
    try {
      for (String mode : modes) {
        Path file = runMode(mode, root, diffCommit, List.of(args), out, started);
        out.println("Wrote " + file);
      }
      return 0;
    } catch (IOException | RuntimeException e) {
      err.println("Failed: " + e.getMessage());
      return 1;
    }
  }

  /** Runs one mode, prints its summary and writes its report into the run folder. */
  private static Path runMode(
      String mode,
      Path root,
      String diffCommit,
      List<String> args,
      PrintStream out,
      LocalDateTime started)
      throws IOException {
    // Source metrics describe the checkout; runtime describes the code built into the JAR.
    Provenance provenance =
        "runtime".equals(mode) ? Provenance.forRuntime(args) : Provenance.forStatic(root, args);
    Object results;
    String diffFile = null;
    if ("loc".equals(mode)) {
      LocCounter.LocReport loc = new LocCounter().count(root);
      printLoc(out, loc);
      results = loc;
    } else if ("complexity".equals(mode)) {
      ComplexityCounter.ComplexityReport complexity = new ComplexityCounter().count(root);
      printComplexity(out, complexity);
      results = complexity;
    } else if ("diff".equals(mode)) {
      DiffCounter counter = new DiffCounter(root);
      DiffCounter.DiffReport diff =
          diffCommit == null ? counter.workingTree() : counter.commit(diffCommit);
      printDiff(out, diff);
      results = diff;
      diffFile = DiffCounter.fileName(diff.target(), diff.targetSubject());
    } else {
      out.println("Running runtime benchmark " + RuntimeBenchmark.Config.DEFAULT + " ...");
      RuntimeBenchmark.Result runtime =
          new RuntimeBenchmark(
                  RuntimeBenchmark.Config.DEFAULT,
                  RuntimeBenchmark.defaultEngines(),
                  RuntimeBenchmark.defaultWorkloads())
              .runBenchmarks();
      printRuntime(out, runtime);
      results = runtime;
    }
    if (!"diff".equals(mode)) {
      String dirty =
          provenance.commitDirty() == null
              ? ""
              : provenance.commitDirty() ? ", uncommitted changes" : ", clean";
      out.println(
          "Commit: " + provenance.commitSha() + " (" + provenance.commitShaSource() + dirty + ")");
    }
    Report report = new Report(mode, provenance, results);
    if (diffFile != null) {
      return writeOver(root.resolve("benchmarks").resolve("output"), diffFile, report);
    }
    return write(root, report, started);
  }

  /**
   * Writes to {@code <dir>/<name>.json}, replacing an earlier report with the same name: a rerun of
   * the same diff gives the latest numbers instead of a new file.
   */
  static Path writeOver(Path dir, String name, Report report) throws IOException {
    Files.createDirectories(dir);
    Path file = dir.resolve(name + ".json");
    new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT).writeValue(file.toFile(), report);
    return file;
  }

  /**
   * Writes to benchmarks/output/results_DDMMYY_HHMMSS/<mode>.json. Runs within the same second
   * share the folder; an existing file is never overwritten (a -2, -3... suffix is added instead).
   */
  static Path write(Path root, Report report, LocalDateTime now) throws IOException {
    Path runDir = root.resolve("benchmarks").resolve("output").resolve(now.format(RUN_FOLDER));
    Files.createDirectories(runDir);
    Path file = runDir.resolve(report.mode() + ".json");
    for (int suffix = 2; Files.exists(file); suffix++) {
      file = runDir.resolve(report.mode() + "-" + suffix + ".json");
    }
    new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT).writeValue(file.toFile(), report);
    return file;
  }

  private static void printLoc(PrintStream out, LocCounter.LocReport loc) {
    out.println(loc.definition());
    for (Map.Entry<String, LocCounter.CategoryCount> entry : loc.categories().entrySet()) {
      out.printf(
          Locale.ROOT,
          "  %-10s %6d lines in %4d files%n",
          entry.getKey(),
          entry.getValue().codeLines(),
          entry.getValue().files());
    }
    out.printf(
        Locale.ROOT,
        "  %-10s %6d lines in %4d files%n",
        "total",
        loc.total().codeLines(),
        loc.total().files());
  }

  private static void printComplexity(
      PrintStream out, ComplexityCounter.ComplexityReport complexity) {
    out.println(complexity.definition());
    for (Map.Entry<String, ComplexityCounter.CategoryComplexity> entry :
        complexity.categories().entrySet()) {
      ComplexityCounter.CategoryComplexity category = entry.getValue();
      String most = category.mostComplex().isEmpty() ? "-" : category.mostComplex().get(0).method();
      out.printf(
          Locale.ROOT,
          "  %-10s %4d methods, total %4d, mean %.2f, median %.1f, max %3d (%s)%n",
          entry.getKey(),
          category.methods(),
          category.total(),
          category.mean(),
          category.median(),
          category.max(),
          most);
    }
  }

  private static void printDiff(PrintStream out, DiffCounter.DiffReport diff) {
    String subject = diff.targetSubject() == null ? "" : " " + diff.targetSubject();
    out.println("Diff of " + diff.target() + subject);
    out.println("  against " + diff.base() + " (" + diff.baseReason() + ")");
    for (Map.Entry<String, DiffCounter.CategoryDiff> entry : diff.categories().entrySet()) {
      printDiffLine(out, entry.getKey(), entry.getValue());
    }
    out.println("  LOC and complexity, before -> after (change):");
    for (Map.Entry<String, DiffCounter.MetricsChange> entry : diff.metrics().entrySet()) {
      DiffCounter.SourceMetrics before = entry.getValue().before();
      DiffCounter.SourceMetrics after = entry.getValue().after();
      DiffCounter.SourceMetrics change = entry.getValue().change();
      out.printf(
          Locale.ROOT,
          "  %-10s LOC %d -> %d (%+d), methods %d -> %d (%+d),"
              + " mean complexity %.2f -> %.2f (%+.2f), max complexity %d -> %d (%+d)%n",
          entry.getKey(),
          before.codeLines(),
          after.codeLines(),
          change.codeLines(),
          before.methods(),
          after.methods(),
          change.methods(),
          before.meanComplexity(),
          after.meanComplexity(),
          change.meanComplexity(),
          before.maxComplexity(),
          after.maxComplexity(),
          change.maxComplexity());
    }
  }

  private static void printDiffLine(PrintStream out, String name, DiffCounter.CategoryDiff diff) {
    out.printf(
        Locale.ROOT,
        "  %-10s %3d modified, %3d added, %3d deleted, +%d -%d lines%n",
        name,
        diff.modified(),
        diff.added(),
        diff.deleted(),
        diff.linesAdded(),
        diff.linesDeleted());
  }

  private static void printRuntime(PrintStream out, RuntimeBenchmark.Result result) {
    for (Map.Entry<String, RuntimeBenchmark.WorkloadResult> workload :
        result.workloads().entrySet()) {
      out.println(workload.getKey() + ":");
      String unit = workload.getValue().stepUnit();
      for (Map.Entry<String, RuntimeBenchmark.EngineSummary> entry :
          workload.getValue().engines().entrySet()) {
        RuntimeBenchmark.EngineSummary summary = entry.getValue();
        out.printf(
            Locale.ROOT,
            "  %-10s median %.3f ms (min %.3f, max %.3f), %.1f ns/%s%n",
            entry.getKey(),
            summary.medianMs(),
            summary.minMs(),
            summary.maxMs(),
            summary.medianNsPerStep(),
            unit);
      }
    }
  }
}

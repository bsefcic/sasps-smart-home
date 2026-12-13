package ro.upb.sasps.smarthome.benchmarks;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.regex.Pattern;

/**
 * Environment and source revision recorded next to every result. reproduceCommands are the commands
 * that rebuild the measured code and repeat the run, from the repository root.
 */
public record Provenance(
    String commitSha,
    String commitShaSource,
    Boolean commitDirty,
    String timestampUtc,
    List<String> arguments,
    List<String> reproduceCommands,
    String mavenVersion,
    String javaVersion,
    String javaVendor,
    String javaVmName,
    String osName,
    String osVersion,
    String osArch,
    int availableProcessors) {

  private static final Pattern SHA = Pattern.compile("[0-9a-f]{40}|[0-9a-f]{64}");

  /** Written into the JAR by git-commit-id-maven-plugin (see benchmarks/pom.xml). */
  static final String BUILD_INFO_RESOURCE = "/benchmarks-git.properties";

  /** Maven version used for the build, written by resource filtering (see benchmarks/pom.xml). */
  static final String MAVEN_INFO_RESOURCE = "/benchmarks-build.properties";

  static final String JAR_COMMAND = "java -jar benchmarks/target/smart-home-benchmarks.jar";

  /** Commit the running code was built from, as embedded at build time. */
  record BuildInfo(String commitSha, boolean dirty) {}

  /**
   * For runtime: the SHA embedded in the JAR at build time, since it describes the code actually
   * being measured. Recorded as unknown if the JAR carries none.
   */
  public static Provenance forRuntime(List<String> arguments) {
    Optional<BuildInfo> build = readBuildInfo();
    return build.isPresent()
        ? of(build.get().commitSha(), "build", build.get().dirty(), arguments)
        : of("unknown", "unavailable", null, arguments);
  }

  /**
   * For the static measurements (loc, complexity and diff), which read source files rather than run
   * code: HEAD of the checkout being measured, read from its .git directory, and whether the
   * measured source folders differ from it. Recorded as unknown if HEAD cannot be read.
   */
  public static Provenance forStatic(Path repositoryRoot, List<String> arguments) {
    Optional<String> head = readCommitSha(repositoryRoot);
    return head.isPresent()
        ? of(head.get(), ".git", sourcesDirty(repositoryRoot), arguments)
        : of("unknown", "unavailable", null, arguments);
  }

  /**
   * Whether the LOC source folders hold uncommitted changes (modified, staged, deleted or untracked
   * .java files), which loc and complexity would count but HEAD does not contain. Changes elsewhere
   * do not affect those numbers and are ignored. Null if git cannot be run.
   */
  static Boolean sourcesDirty(Path repositoryRoot) {
    List<String> args =
        new ArrayList<>(List.of("status", "--porcelain", "--untracked-files=all", "--"));
    args.addAll(LocCounter.sourcePathspecs());
    try {
      return !new Git(repositoryRoot).output(args).isBlank();
    } catch (IOException e) {
      return null;
    }
  }

  private static Provenance of(String sha, String source, Boolean dirty, List<String> arguments) {
    return new Provenance(
        sha,
        source,
        dirty,
        Instant.now().truncatedTo(ChronoUnit.MILLIS).toString(),
        List.copyOf(arguments),
        reproduceCommands(sha, arguments),
        readProperty(MAVEN_INFO_RESOURCE, "maven.version").orElse("unknown"),
        System.getProperty("java.version"),
        System.getProperty("java.vendor"),
        System.getProperty("java.vm.name"),
        System.getProperty("os.name"),
        System.getProperty("os.version"),
        System.getProperty("os.arch"),
        Runtime.getRuntime().availableProcessors());
  }

  /** Checkout (when the commit is known), build, then the same benchmark command. */
  static List<String> reproduceCommands(String sha, List<String> arguments) {
    List<String> commands = new ArrayList<>();
    if (SHA.matcher(sha).matches()) {
      commands.add("git checkout " + sha);
    }
    commands.add("./mvnw clean verify");
    commands.add(
        arguments.isEmpty() ? JAR_COMMAND : JAR_COMMAND + " " + String.join(" ", arguments));
    return List.copyOf(commands);
  }

  static Optional<BuildInfo> readBuildInfo() {
    Optional<String> dirty = readProperty(BUILD_INFO_RESOURCE, "git.dirty");
    return readProperty(BUILD_INFO_RESOURCE, "git.commit.id")
        .flatMap(Provenance::validSha)
        .map(sha -> new BuildInfo(sha, dirty.map(Boolean::parseBoolean).orElse(false)));
  }

  private static Optional<String> readProperty(String resource, String key) {
    try (InputStream in = Provenance.class.getResourceAsStream(resource)) {
      if (in == null) {
        return Optional.empty();
      }
      Properties properties = new Properties();
      properties.load(in);
      String value = properties.getProperty(key);
      return value == null || value.isBlank() || value.startsWith("${")
          ? Optional.empty()
          : Optional.of(value.trim());
    } catch (IOException | RuntimeException e) {
      return Optional.empty();
    }
  }

  /**
   * Reads HEAD directly from the .git directory, so the git executable is not required. Supports
   * branches (loose or packed refs), detached HEAD and worktrees. Does not detect uncommitted
   * changes.
   */
  static Optional<String> readCommitSha(Path repositoryRoot) {
    try {
      Path dotGit = repositoryRoot.resolve(".git");
      Path gitDir;
      if (Files.isDirectory(dotGit)) {
        gitDir = dotGit;
      } else if (Files.isRegularFile(dotGit)) {
        String content = read(dotGit);
        if (!content.startsWith("gitdir:")) {
          return Optional.empty();
        }
        gitDir = repositoryRoot.resolve(content.substring("gitdir:".length()).trim()).normalize();
      } else {
        return Optional.empty();
      }

      Path commonDir = gitDir;
      Path commonDirFile = gitDir.resolve("commondir");
      if (Files.isRegularFile(commonDirFile)) {
        commonDir = gitDir.resolve(read(commonDirFile)).normalize();
      }

      String head = read(gitDir.resolve("HEAD"));
      if (!head.startsWith("ref:")) {
        return validSha(head);
      }
      String ref = head.substring("ref:".length()).trim();
      for (Path dir : List.of(gitDir, commonDir)) {
        Path loose = dir.resolve(ref);
        if (Files.isRegularFile(loose)) {
          return validSha(read(loose));
        }
      }
      Path packed = commonDir.resolve("packed-refs");
      if (Files.isRegularFile(packed)) {
        for (String line : Files.readAllLines(packed, StandardCharsets.UTF_8)) {
          String[] parts = line.trim().split(" ");
          if (parts.length == 2 && parts[1].equals(ref)) {
            return validSha(parts[0]);
          }
        }
      }
      return Optional.empty();
    } catch (IOException | RuntimeException e) {
      return Optional.empty();
    }
  }

  private static Optional<String> validSha(String value) {
    String trimmed = value.trim();
    return SHA.matcher(trimmed).matches() ? Optional.of(trimmed) : Optional.empty();
  }

  private static String read(Path file) throws IOException {
    return Files.readString(file, StandardCharsets.UTF_8).trim();
  }
}

package ro.upb.sasps.smarthome.benchmarks;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import ro.upb.sasps.smarthome.benchmarks.ComplexityCounter.CategoryComplexity;
import ro.upb.sasps.smarthome.benchmarks.ComplexityCounter.MethodComplexity;

/**
 * Git diff statistics per category ({@link LocCounter#SOURCE_GLOBS}): files modified, added and
 * deleted, lines added and deleted, plus LOC and cyclomatic complexity before and after. Either one
 * commit against its first parent, or the working tree (with uncommitted and untracked files)
 * against its merge base with {@code main}.
 */
public final class DiffCounter {

  public static final String DEFINITION =
      "git diff --numstat/--name-status with rename detection (-M), limited to .java files in the"
          + " LOC source folders. Modified = M, R, T; added = A, C (and untracked files in"
          + " working-tree mode); deleted = D. Lines are raw git line counts (comments and blank"
          + " lines included). Before/after metrics (LOC, methods, mean and max complexity per"
          + " method) are the loc and complexity measures on the base tree and on the target tree (the files on disk in working-tree mode); the same"
          + " numbers come from checking out each side and running the loc and complexity modes.";

  /** Same option set for every call, so local git configuration cannot change the result. */
  private static final List<String> DIFF_OPTIONS =
      List.of("diff", "--no-color", "--no-ext-diff", "--no-textconv", "-M", "-z");

  private static final List<String> MAIN_REFS = List.of("main", "origin/main");

  static final String WORKING_TREE = "working tree";

  /** Longest commit-subject part of a report file name, cut at a word boundary. */
  static final int MAX_NAME_LENGTH = 60;

  public record CategoryDiff(
      int modified, int added, int deleted, long linesAdded, long linesDeleted) {}

  /** LOC, method count and per-method complexity of one category on one side of the diff. */
  public record SourceMetrics(
      long codeLines, int methods, double meanComplexity, int maxComplexity) {

    static SourceMetrics of(long codeLines, List<MethodComplexity> methods) {
      CategoryComplexity summary = ComplexityCounter.summarize(methods);
      return new SourceMetrics(codeLines, summary.methods(), summary.mean(), summary.max());
    }

    /** Field-by-field difference {@code this - before}. */
    SourceMetrics minus(SourceMetrics before) {
      return new SourceMetrics(
          codeLines - before.codeLines,
          methods - before.methods,
          meanComplexity - before.meanComplexity,
          maxComplexity - before.maxComplexity);
    }
  }

  public record MetricsChange(SourceMetrics before, SourceMetrics after, SourceMetrics change) {}

  public record FileChange(
      String path, String category, String status, long linesAdded, long linesDeleted) {}

  /**
   * {@code target} is a commit SHA or "working tree"; {@code baseReason} says how the base was
   * chosen. {@code gitCommands} reproduce the numbers by hand.
   */
  public record DiffReport(
      String definition,
      String target,
      String targetSubject,
      String base,
      String baseReason,
      Map<String, String> categoryGlobs,
      List<String> gitCommands,
      Map<String, CategoryDiff> categories,
      Map<String, MetricsChange> metrics,
      List<FileChange> files) {}

  private final Path root;
  private final ComplexityCounter complexityCounter = new ComplexityCounter();

  public DiffCounter(Path root) {
    this.root = root.toAbsolutePath().normalize();
  }

  /** One commit against its first parent. Works for squash, regular and merge commits. */
  public DiffReport commit(String revision) throws IOException {
    String sha = git("rev-parse", "--verify", revision + "^{commit}").strip();
    String[] shaAndParents = git("rev-list", "--parents", "-n", "1", sha).strip().split(" ");
    if (shaAndParents.length < 2) {
      throw new IOException("Commit " + sha + " has no parent to compare with");
    }
    String base = shaAndParents[1];
    String reason =
        shaAndParents.length == 2
            ? "parent of " + shortSha(sha)
            : "first parent of merge commit " + shortSha(sha);
    String subject = git("log", "-1", "--format=%s", sha).strip();
    return measure(sha, subject, base, reason, sha);
  }

  /**
   * The working tree, including uncommitted and untracked files, against merge-base(HEAD, main).
   */
  public DiffReport workingTree() throws IOException {
    String mainRef = null;
    for (String candidate : MAIN_REFS) {
      if (gitSucceeds("rev-parse", "--verify", "--quiet", candidate + "^{commit}")) {
        mainRef = candidate;
        break;
      }
    }
    if (mainRef == null) {
      throw new IOException("Neither main nor origin/main exists; pass a commit to diff");
    }
    String base = git("merge-base", "HEAD", mainRef).strip();
    String head = git("rev-parse", "HEAD").strip();
    String reason = "merge-base of HEAD (" + shortSha(head) + ") and " + mainRef;
    return measure(WORKING_TREE, null, base, reason, null);
  }

  /**
   * Report file name without extension: {@code diff_current} for the working tree, otherwise {@code
   * diff_<short sha>_<subject>}, with the subject lower-cased, without diacritics and with every
   * run of other characters turned into one dash.
   */
  static String fileName(String target, String subject) {
    if (WORKING_TREE.equals(target)) {
      return "diff_current";
    }
    String name =
        Normalizer.normalize(subject == null ? "" : subject, Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "")
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("^-|-$", "");
    if (name.length() > MAX_NAME_LENGTH) {
      int cut = name.lastIndexOf('-', MAX_NAME_LENGTH);
      name = name.substring(0, cut > 0 ? cut : MAX_NAME_LENGTH);
    }
    String sha = "diff_" + shortSha(target);
    return name.isEmpty() ? sha : sha + "_" + name;
  }

  /** {@code targetRevision} is null for the working tree. */
  private DiffReport measure(
      String target, String subject, String base, String reason, String targetRevision)
      throws IOException {
    boolean includeUntracked = targetRevision == null;
    List<String> revisions = includeUntracked ? List.of(base) : List.of(base, targetRevision);
    List<String> pathspecs = pathspecs();
    String nameStatus = git(diffArgs("--name-status", revisions, pathspecs));
    String numstat = git(diffArgs("--numstat", revisions, pathspecs));
    Map<String, Long> untracked = new LinkedHashMap<>();
    List<String> commands = new ArrayList<>();
    commands.add(command(diffArgs("--name-status", revisions, pathspecs)));
    commands.add(command(diffArgs("--numstat", revisions, pathspecs)));
    if (includeUntracked) {
      List<String> lsFiles = new ArrayList<>(List.of("ls-files", "--others", "--exclude-standard"));
      lsFiles.add("-z");
      lsFiles.add("--");
      lsFiles.addAll(pathspecs);
      for (String path : git(lsFiles).split("\0")) {
        if (!path.isEmpty()) {
          untracked.put(path, countLines(Files.readString(root.resolve(path))));
        }
      }
      commands.add(command(lsFiles));
    }
    List<FileChange> files = parse(nameStatus, numstat, untracked);
    Map<String, SourceMetrics> before = metrics(sourcesAt(base));
    Map<String, SourceMetrics> after =
        metrics(includeUntracked ? sourcesOnDisk() : sourcesAt(targetRevision));
    Map<String, MetricsChange> metrics = new LinkedHashMap<>();
    before.forEach(
        (category, old) -> {
          SourceMetrics now = after.get(category);
          metrics.put(category, new MetricsChange(old, now, now.minus(old)));
        });
    return new DiffReport(
        DEFINITION,
        target,
        subject,
        base,
        reason,
        globs(),
        List.copyOf(commands),
        summarize(files),
        metrics,
        files);
  }

  /**
   * LOC and complexity per category, from repository-relative path to source text, counted with the
   * same code as the loc and complexity modes.
   */
  Map<String, SourceMetrics> metrics(Map<String, String> sources) throws IOException {
    Map<String, SourceMetrics> metrics = new LinkedHashMap<>();
    List<String> categories = List.of(LocCounter.BASELINE, LocCounter.PATTERNS, LocCounter.SHARED);
    for (String category : categories) {
      long lines = 0;
      List<MethodComplexity> methods = new ArrayList<>();
      for (Map.Entry<String, String> source : sources.entrySet()) {
        if (category(source.getKey()).equals(category)) {
          lines += LocCounter.countCodeLines(source.getValue());
          methods.addAll(complexityCounter.measure(source.getValue(), source.getKey()));
        }
      }
      metrics.put(category, SourceMetrics.of(lines, methods));
    }
    return metrics;
  }

  /** The LOC source files of a commit, read from git without touching the working tree. */
  private Map<String, String> sourcesAt(String revision) throws IOException {
    List<String> paths = new ArrayList<>();
    for (String path : git("ls-tree", "-r", "-z", "--name-only", revision).split("\0")) {
      if (isSource(path)) {
        paths.add(path);
      }
    }
    StringBuilder requests = new StringBuilder();
    for (String path : paths) {
      requests.append(revision).append(':').append(path).append('\n');
    }
    RawResult result =
        runRaw(
            List.of("cat-file", "--batch"), requests.toString().getBytes(StandardCharsets.UTF_8));
    if (result.exitCode() != 0) {
      throw new IOException("git cat-file --batch failed: " + result.stderr().strip());
    }
    // Each answer is "<oid> blob <size>\n", the content, then "\n".
    byte[] out = result.stdout();
    Map<String, String> sources = new TreeMap<>();
    int position = 0;
    for (String path : paths) {
      int headerEnd = position;
      while (out[headerEnd] != '\n') {
        headerEnd++;
      }
      String[] header =
          new String(out, position, headerEnd - position, StandardCharsets.UTF_8).split(" ");
      if (header.length != 3 || !"blob".equals(header[1])) {
        throw new IOException("Cannot read " + revision + ":" + path + " from git");
      }
      int size = Integer.parseInt(header[2]);
      sources.put(path, new String(out, headerEnd + 1, size, StandardCharsets.UTF_8));
      position = headerEnd + 1 + size + 1;
    }
    return sources;
  }

  /** The LOC source files on disk, as the loc and complexity modes walk them. */
  private Map<String, String> sourcesOnDisk() throws IOException {
    Map<String, String> sources = new TreeMap<>();
    for (List<Path> sourceRoots : LocCounter.sourceRoots(root).values()) {
      for (Path sourceRoot : sourceRoots) {
        for (Path file : LocCounter.javaFiles(sourceRoot)) {
          sources.put(
              root.relativize(file).toString().replace('\\', '/'),
              Files.readString(file, StandardCharsets.UTF_8));
        }
      }
    }
    return sources;
  }

  /** Whether a repository path is a .java file in one of the LOC source folders. */
  static boolean isSource(String path) {
    if (!path.endsWith(".java")) {
      return false;
    }
    if (path.startsWith("implementations/baseline/src/main/java/")
        || path.startsWith("implementations/patterns/src/main/java/")) {
      return true;
    }
    String[] parts = path.split("/", 3);
    return parts.length == 3 && "shared".equals(parts[0]) && parts[2].startsWith("src/main/java/");
  }

  /** Joins git's {@code -z} name-status and numstat output, plus untracked files, per file. */
  static List<FileChange> parse(String nameStatus, String numstat, Map<String, Long> untracked) {
    Map<String, long[]> lines = new HashMap<>();
    String[] numTokens = numstat.split("\0");
    for (int i = 0; i < numTokens.length; i++) {
      if (numTokens[i].isEmpty()) {
        continue;
      }
      String[] parts = numTokens[i].split("\t", 3);
      // A rename has an empty path field, followed by the old and the new path as tokens.
      String path = parts[2].isEmpty() ? numTokens[i += 2] : parts[2];
      lines.put(path, new long[] {count(parts[0]), count(parts[1])});
    }

    List<FileChange> files = new ArrayList<>();
    String[] tokens = nameStatus.split("\0");
    for (int i = 0; i < tokens.length; i++) {
      if (tokens[i].isEmpty()) {
        continue;
      }
      String status = tokens[i].substring(0, 1);
      // Renames and copies list the old and the new path; the others list one path.
      String path = "R".equals(status) || "C".equals(status) ? tokens[i += 2] : tokens[++i];
      long[] counts = lines.getOrDefault(path, new long[2]);
      files.add(new FileChange(path, category(path), status, counts[0], counts[1]));
    }
    untracked.forEach(
        (path, count) -> files.add(new FileChange(path, category(path), "?", count, 0)));
    return files;
  }

  static String category(String path) {
    if (path.startsWith("implementations/baseline/")) {
      return LocCounter.BASELINE;
    }
    if (path.startsWith("implementations/patterns/")) {
      return LocCounter.PATTERNS;
    }
    if (path.startsWith("shared/")) {
      return LocCounter.SHARED;
    }
    throw new IllegalArgumentException("Path outside the LOC categories: " + path);
  }

  static Map<String, CategoryDiff> summarize(List<FileChange> files) {
    Map<String, CategoryDiff> categories = new LinkedHashMap<>();
    for (String category : List.of(LocCounter.BASELINE, LocCounter.PATTERNS, LocCounter.SHARED)) {
      categories.put(
          category,
          total(files.stream().filter(file -> file.category().equals(category)).toList()));
    }
    return categories;
  }

  static CategoryDiff total(List<FileChange> files) {
    int modified = 0;
    int added = 0;
    int deleted = 0;
    long linesAdded = 0;
    long linesDeleted = 0;
    for (FileChange file : files) {
      switch (file.status()) {
        case "A", "C", "?" -> added++;
        case "D" -> deleted++;
        default -> modified++;
      }
      linesAdded += file.linesAdded();
      linesDeleted += file.linesDeleted();
    }
    return new CategoryDiff(modified, added, deleted, linesAdded, linesDeleted);
  }

  /** Lines as git counts them: newline characters, plus one for an unterminated last line. */
  static long countLines(String content) {
    long count = content.chars().filter(c -> c == '\n').count();
    return content.isEmpty() || content.endsWith("\n") ? count : count + 1;
  }

  /** git prints "-" instead of line counts for binary files. */
  private static long count(String value) {
    return "-".equals(value) ? 0 : Long.parseLong(value);
  }

  private static Map<String, String> globs() {
    Map<String, String> globs = new LinkedHashMap<>();
    for (String category : List.of(LocCounter.BASELINE, LocCounter.PATTERNS, LocCounter.SHARED)) {
      globs.put(category, LocCounter.SOURCE_GLOBS.get(category));
    }
    return globs;
  }

  private static List<String> pathspecs() {
    return globs().values().stream().map(glob -> ":(glob)" + glob).toList();
  }

  private static List<String> diffArgs(
      String format, List<String> revisions, List<String> pathspecs) {
    List<String> args = new ArrayList<>(DIFF_OPTIONS);
    args.add(format);
    args.addAll(revisions);
    args.add("--");
    args.addAll(pathspecs);
    return args;
  }

  private static String command(List<String> args) {
    StringBuilder line = new StringBuilder("git -c core.quotepath=false");
    for (String arg : args) {
      line.append(' ').append(arg.contains("*") || arg.contains("(") ? "'" + arg + "'" : arg);
    }
    return line.toString();
  }

  private static String shortSha(String sha) {
    return sha.substring(0, Math.min(7, sha.length()));
  }

  private String git(String... args) throws IOException {
    return git(List.of(args));
  }

  private String git(List<String> args) throws IOException {
    Result result = run(args);
    if (result.exitCode() != 0) {
      throw new IOException(
          "git " + String.join(" ", args) + " failed: " + result.stderr().strip());
    }
    return result.stdout();
  }

  private boolean gitSucceeds(String... args) throws IOException {
    return run(List.of(args)).exitCode() == 0;
  }

  private record Result(int exitCode, String stdout, String stderr) {}

  private record RawResult(int exitCode, byte[] stdout, String stderr) {}

  private Result run(List<String> args) throws IOException {
    RawResult raw = runRaw(args, new byte[0]);
    return new Result(
        raw.exitCode(), new String(raw.stdout(), StandardCharsets.UTF_8), raw.stderr());
  }

  /** Runs git with {@code input} on stdin and returns stdout as bytes. */
  private RawResult runRaw(List<String> args, byte[] input) throws IOException {
    List<String> command =
        Stream.concat(
                Stream.of("git", "-C", root.toString(), "-c", "core.quotepath=false"),
                args.stream())
            .toList();
    Process process;
    try {
      process = new ProcessBuilder(command).start();
    } catch (IOException e) {
      throw new IOException("Cannot run git; is it installed and on PATH? " + e.getMessage(), e);
    }
    // Write stdin and read stderr in parallel, so no full pipe can block the process.
    CompletableFuture<Void> stdin =
        CompletableFuture.runAsync(
            () -> {
              try (var stream = process.getOutputStream()) {
                stream.write(input);
              } catch (IOException e) {
                // git exited early; its exit code and stderr report why.
              }
            });
    CompletableFuture<String> stderr =
        CompletableFuture.supplyAsync(() -> readQuietly(process.getErrorStream()));
    byte[] stdout = process.getInputStream().readAllBytes();
    try {
      int exitCode = process.waitFor();
      stdin.join();
      return new RawResult(exitCode, stdout, stderr.join());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("Interrupted while waiting for git", e);
    }
  }

  private static String readQuietly(InputStream stream) {
    try {
      return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      return e.getMessage();
    }
  }
}

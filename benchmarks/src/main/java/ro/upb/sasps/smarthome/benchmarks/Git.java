package ro.upb.sasps.smarthome.benchmarks;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

/**
 * Runs the git executable in one repository. Paths are printed unquoted ({@code
 * core.quotepath=false}), so names with diacritics come back as-is.
 */
final class Git {

  private final Path root;

  Git(Path root) {
    this.root = root.toAbsolutePath().normalize();
  }

  /** Stdout as UTF-8 text; throws if git fails. */
  String output(String... args) throws IOException {
    return output(List.of(args));
  }

  /** Stdout as UTF-8 text; throws if git fails. */
  String output(List<String> args) throws IOException {
    return new String(output(args, new byte[0]), StandardCharsets.UTF_8);
  }

  /** Stdout as bytes, with {@code input} on stdin; throws if git fails. */
  byte[] output(List<String> args, byte[] input) throws IOException {
    Result result = run(args, input);
    if (result.exitCode() != 0) {
      throw new IOException(
          "git " + String.join(" ", args) + " failed: " + result.stderr().strip());
    }
    return result.stdout();
  }

  /** Whether git exits with 0; for checks such as "does this ref exist". */
  boolean succeeds(String... args) throws IOException {
    return run(List.of(args), new byte[0]).exitCode() == 0;
  }

  /** The command as a user would type it in a shell, for reproduction notes. */
  static String commandLine(List<String> args) {
    StringBuilder line = new StringBuilder("git -c core.quotepath=false");
    for (String arg : args) {
      line.append(' ').append(arg.contains("*") || arg.contains("(") ? "'" + arg + "'" : arg);
    }
    return line.toString();
  }

  private record Result(int exitCode, byte[] stdout, String stderr) {}

  private Result run(List<String> args, byte[] input) throws IOException {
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
      return new Result(exitCode, stdout, stderr.join());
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

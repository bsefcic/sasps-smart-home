package ro.upb.sasps.smarthome.contracts;

import java.util.Objects;

/**
 * Result of a window sensor reading, which can trigger one safety command or leave the target as it
 * is.
 */
public record WindowResult(CommandResult result, int executedCommands) {
  public WindowResult {
    Objects.requireNonNull(result, "result");
    boolean validCount =
        result.ok() ? executedCommands == 0 || executedCommands == 1 : executedCommands == 0;
    if (!validCount) {
      throw new IllegalArgumentException(
          "A success executes zero or one commands and an error none");
    }
  }

  public static WindowResult success(int executedCommands) {
    return new WindowResult(CommandResult.success(), executedCommands);
  }

  public static WindowResult failure(CommandResult result) {
    if (Objects.requireNonNull(result, "result").ok()) {
      throw new IllegalArgumentException("A failed reading requires an error");
    }
    return new WindowResult(result, 0);
  }
}

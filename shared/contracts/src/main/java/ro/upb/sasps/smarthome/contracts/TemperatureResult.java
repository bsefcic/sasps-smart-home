package ro.upb.sasps.smarthome.contracts;

import java.util.Objects;

/** Result of a reading, which can run one thermostat command or leave the target as it is. */
public record TemperatureResult(CommandResult result, int executedCommands) {
  public TemperatureResult {
    Objects.requireNonNull(result, "result");
    boolean validCount =
        result.ok() ? executedCommands == 0 || executedCommands == 1 : executedCommands == 0;
    if (!validCount) {
      throw new IllegalArgumentException(
          "A success executes zero or one commands and an error none");
    }
  }

  public static TemperatureResult success(int executedCommands) {
    return new TemperatureResult(CommandResult.success(), executedCommands);
  }

  public static TemperatureResult failure(CommandResult result) {
    if (Objects.requireNonNull(result, "result").ok()) {
      throw new IllegalArgumentException("A failed reading requires an error");
    }
    return new TemperatureResult(result, 0);
  }
}

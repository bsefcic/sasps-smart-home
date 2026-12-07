package ro.upb.sasps.smarthome.contracts;

import java.util.Objects;

/** Result of a reading, which can run one thermostat command or leave the target as it is. */
public record TemperatureResult(CommandResult result, int executedCommands) {
  public TemperatureResult {
    Objects.requireNonNull(result, "result");
    if (executedCommands != 0 && (executedCommands != 1 || !result.ok())) {
      throw new IllegalArgumentException("Only a successful reading can run one command");
    }
  }

  public static TemperatureResult success(int executedCommands) {
    return new TemperatureResult(CommandResult.success(), executedCommands);
  }
}

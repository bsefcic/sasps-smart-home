package ro.upb.sasps.smarthome.patterns;

import java.util.Objects;
import ro.upb.sasps.smarthome.contracts.CommandResult;

public final class HouseholdRuleException extends IllegalArgumentException {
  private static final long serialVersionUID = 1L;
  private final transient CommandResult result;

  public HouseholdRuleException(CommandResult result) {
    super(Objects.requireNonNull(result, "result").message());
    if (result.ok()) {
      throw new IllegalArgumentException("A rule violation must be an error");
    }
    this.result = result;
  }

  public CommandResult result() {
    return result;
  }
}

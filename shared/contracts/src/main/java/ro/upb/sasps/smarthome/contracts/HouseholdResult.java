package ro.upb.sasps.smarthome.contracts;

import java.util.List;
import java.util.Objects;

public record HouseholdResult(CommandResult result, List<HouseholdMember> members) {
  public HouseholdResult {
    Objects.requireNonNull(result, "result");
    members = List.copyOf(members);
    if (result.ok() == members.isEmpty()) {
      throw new IllegalArgumentException("A success lists members and an error lists none");
    }
  }

  public static HouseholdResult success(List<HouseholdMember> members) {
    return new HouseholdResult(CommandResult.success(), members);
  }

  public static HouseholdResult failure(CommandResult result) {
    return new HouseholdResult(result, List.of());
  }
}

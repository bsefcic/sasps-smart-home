package ro.upb.sasps.smarthome.contracts;

import java.util.Objects;

/** A member and its role; the name is stored in lowercase, as the contract compares names. */
public record HouseholdMember(String name, MemberRole role) {
  public HouseholdMember {
    name = ContractChecks.normalizeMemberName(name);
    Objects.requireNonNull(role, "role");
  }
}

package ro.upb.sasps.smarthome.patterns;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import ro.upb.sasps.smarthome.contracts.CommandResult;
import ro.upb.sasps.smarthome.contracts.ContractChecks;
import ro.upb.sasps.smarthome.contracts.MemberRole;

/**
 * Database of the members of one home and their roles. Each PatternsHome owns its own instance.
 *
 * <p>Package-private: code outside this package reaches it only through {@link HouseholdProxy}.
 */
final class Household implements HouseholdMembers {
  private final Map<String, MemberRole> members = new LinkedHashMap<>();

  Household() {
    members.put("ana", MemberRole.OWNER);
    members.put("mihai", MemberRole.ADULT);
    members.put("ioana", MemberRole.CHILD);
  }

  /** Adds a new member; the household has exactly one owner, so nobody else can be added as one. */
  @Override
  public synchronized void add(String name, MemberRole role) {
    String key = ContractChecks.normalizeMemberName(name);
    Objects.requireNonNull(role, "role");
    if (role == MemberRole.OWNER) {
      throw new HouseholdRuleException(CommandResult.ownerRoleNotAssignable());
    }
    if (members.putIfAbsent(key, role) != null) {
      throw new HouseholdRuleException(CommandResult.memberExists(key));
    }
  }

  /**
   * Changes the role of an existing member; fails if the member does not exist. The owner role is
   * moved only by {@link #transferOwnership}.
   */
  @Override
  public synchronized void changeRole(String name, MemberRole role) {
    String key = ContractChecks.normalizeMemberName(name);
    Objects.requireNonNull(role, "role");
    if (role == MemberRole.OWNER) {
      throw new HouseholdRuleException(CommandResult.ownerRoleNotAssignable());
    }
    if (key.equals(owner())) {
      throw new HouseholdRuleException(CommandResult.ownerIsFixed());
    }
    if (members.replace(key, role) == null) {
      throw new HouseholdRuleException(CommandResult.unknownMember(key));
    }
  }

  /** Removes a member and returns whether it existed; the owner cannot be removed. */
  @Override
  public synchronized boolean remove(String name) {
    String key = ContractChecks.normalizeMemberName(name);
    if (key.equals(owner())) {
      throw new HouseholdRuleException(CommandResult.ownerIsFixed());
    }
    return members.remove(key) != null;
  }

  /** Makes an existing member the owner in one atomic step; the previous owner becomes an adult. */
  @Override
  public synchronized void transferOwnership(String newOwner) {
    String key = ContractChecks.normalizeMemberName(newOwner);
    if (!members.containsKey(key)) {
      throw new HouseholdRuleException(CommandResult.unknownMember(key));
    }
    members.replace(owner(), MemberRole.ADULT);
    members.replace(key, MemberRole.OWNER);
  }

  @Override
  public synchronized Optional<MemberRole> roleOf(String name) {
    return Optional.ofNullable(members.get(ContractChecks.normalizeMemberName(name)));
  }

  /** Read-only copy of the current members, in the order they were added. */
  @Override
  public synchronized Map<String, MemberRole> members() {
    return Collections.unmodifiableMap(new LinkedHashMap<>(members));
  }

  /** The single owner; the methods above keep exactly one. */
  private String owner() {
    for (Map.Entry<String, MemberRole> member : members.entrySet()) {
      if (member.getValue() == MemberRole.OWNER) {
        return member.getKey();
      }
    }
    throw new IllegalStateException("The household has no owner");
  }
}

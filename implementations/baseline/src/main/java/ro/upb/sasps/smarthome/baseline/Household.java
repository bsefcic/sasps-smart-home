package ro.upb.sasps.smarthome.baseline;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import ro.upb.sasps.smarthome.contracts.CommandResult;
import ro.upb.sasps.smarthome.contracts.ContractChecks;
import ro.upb.sasps.smarthome.contracts.MemberRole;

/**
 * Database of the members of one home and their roles. Each BaselineHome owns its own instance.
 *
 * <p>Without a proxy, access control is part of every method: the caller passes its own name as
 * {@code requester}. Every member can read the list; only the owner can change it.
 */
public final class Household {
  private final Map<String, MemberRole> members = new LinkedHashMap<>();

  public Household() {
    members.put("ana", MemberRole.OWNER);
    members.put("mihai", MemberRole.ADULT);
    members.put("ioana", MemberRole.CHILD);
  }

  /** Adds a new member; the household has exactly one owner, so nobody else can be added as one. */
  public synchronized void add(String requester, String name, MemberRole role) {
    requireOwner(requester);
    String lowerCaseName = normalize(name);
    Objects.requireNonNull(role, "role");
    if (role == MemberRole.OWNER) {
      throw new HouseholdRuleException(CommandResult.ownerRoleNotAssignable());
    }
    if (members.putIfAbsent(lowerCaseName, role) != null) {
      throw new HouseholdRuleException(CommandResult.memberExists(lowerCaseName));
    }
  }

  /**
   * Changes the role of an existing member; fails if the member does not exist. The owner role is
   * moved only by {@link #transferOwnership}.
   */
  public synchronized void changeRole(String requester, String name, MemberRole role) {
    requireOwner(requester);
    String lowerCaseName = normalize(name);
    Objects.requireNonNull(role, "role");
    if (role == MemberRole.OWNER) {
      throw new HouseholdRuleException(CommandResult.ownerRoleNotAssignable());
    }
    if (lowerCaseName.equals(owner())) {
      throw new HouseholdRuleException(CommandResult.ownerIsFixed());
    }
    if (members.replace(lowerCaseName, role) == null) {
      throw new HouseholdRuleException(CommandResult.unknownMember(lowerCaseName));
    }
  }

  /** Removes a member and returns whether it existed; the owner cannot be removed. */
  public synchronized boolean remove(String requester, String name) {
    requireOwner(requester);
    String lowerCaseName = normalize(name);
    if (lowerCaseName.equals(owner())) {
      throw new HouseholdRuleException(CommandResult.ownerIsFixed());
    }
    return members.remove(lowerCaseName) != null;
  }

  /** Makes an existing member the owner in one atomic step; the previous owner becomes an adult. */
  public synchronized void transferOwnership(String requester, String newOwner) {
    requireOwner(requester);
    String lowerCaseName = normalize(newOwner);
    if (!members.containsKey(lowerCaseName)) {
      throw new HouseholdRuleException(CommandResult.unknownMember(lowerCaseName));
    }
    members.replace(owner(), MemberRole.ADULT);
    members.replace(lowerCaseName, MemberRole.OWNER);
  }

  public synchronized Optional<MemberRole> roleOf(String requester, String name) {
    requireMember(requester);
    return Optional.ofNullable(members.get(normalize(name)));
  }

  /** Read-only copy of the current members, in the order they were added. */
  public synchronized Map<String, MemberRole> members(String requester) {
    requireMember(requester);
    return Collections.unmodifiableMap(new LinkedHashMap<>(members));
  }

  private void requireOwner(String requester) {
    if (requireMember(requester) != MemberRole.OWNER) {
      throw new AccessDeniedException(requester + " is not an owner");
    }
  }

  private MemberRole requireMember(String requester) {
    MemberRole role = members.get(normalize(requester));
    if (role == null) {
      throw new AccessDeniedException(requester + " is not a household member");
    }
    return role;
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

  private static String normalize(String name) {
    return ContractChecks.normalizeMemberName(name);
  }
}

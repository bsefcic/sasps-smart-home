package ro.upb.sasps.smarthome.patterns;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import ro.upb.sasps.smarthome.contracts.MemberRole;

/** Simple in-memory household for tests, without the rules of the real Household. */
final class FakeHouseholdMembers implements HouseholdMembers {
  private final Map<String, MemberRole> members = new LinkedHashMap<>();

  FakeHouseholdMembers(Map<String, MemberRole> initialMembers) {
    members.putAll(initialMembers);
  }

  @Override
  public synchronized void add(String name, MemberRole role) {
    if (members.putIfAbsent(name, role) != null) {
      throw new IllegalArgumentException("Member already exists: " + name);
    }
  }

  @Override
  public synchronized void changeRole(String name, MemberRole role) {
    if (members.replace(name, role) == null) {
      throw new IllegalArgumentException("Unknown member: " + name);
    }
  }

  @Override
  public synchronized boolean remove(String name) {
    return members.remove(name) != null;
  }

  @Override
  public synchronized void transferOwnership(String newOwner) {
    members.replaceAll((name, role) -> role == MemberRole.OWNER ? MemberRole.ADULT : role);
    members.replace(newOwner, MemberRole.OWNER);
  }

  @Override
  public synchronized Optional<MemberRole> roleOf(String name) {
    return Optional.ofNullable(members.get(name));
  }

  @Override
  public synchronized Map<String, MemberRole> members() {
    return Map.copyOf(members);
  }
}

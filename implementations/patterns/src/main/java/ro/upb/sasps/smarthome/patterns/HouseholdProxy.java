package ro.upb.sasps.smarthome.patterns;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import ro.upb.sasps.smarthome.contracts.MemberRole;

/**
 * Protection proxy: the household as seen by one member. Every current member can read the list;
 * only the owner can add, change or remove members and hand the owner role to someone else. The
 * engine creates one proxy per request, for the member named in that request.
 */
public final class HouseholdProxy implements HouseholdMembers {
  private final HouseholdMembers target;
  private final String requester;

  public HouseholdProxy(HouseholdMembers target, String requester) {
    this.target = Objects.requireNonNull(target, "target");
    this.requester = Objects.requireNonNull(requester, "requester");
  }

  @Override
  public void add(String name, MemberRole role) {
    synchronized (target) {
      requireOwner();
      target.add(name, role);
    }
  }

  @Override
  public void changeRole(String name, MemberRole role) {
    synchronized (target) {
      requireOwner();
      target.changeRole(name, role);
    }
  }

  @Override
  public boolean remove(String name) {
    synchronized (target) {
      requireOwner();
      return target.remove(name);
    }
  }

  @Override
  public void transferOwnership(String newOwner) {
    synchronized (target) {
      requireOwner();
      target.transferOwnership(newOwner);
    }
  }

  @Override
  public Optional<MemberRole> roleOf(String name) {
    synchronized (target) {
      requireMember();
      return target.roleOf(name);
    }
  }

  @Override
  public Map<String, MemberRole> members() {
    synchronized (target) {
      requireMember();
      return target.members();
    }
  }

  private void requireOwner() {
    if (requireMember() != MemberRole.OWNER) {
      throw new AccessDeniedException(requester + " is not an owner");
    }
  }

  private MemberRole requireMember() {
    return target
        .roleOf(requester)
        .orElseThrow(() -> new AccessDeniedException(requester + " is not a household member"));
  }
}

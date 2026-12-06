package ro.upb.sasps.smarthome.patterns;

import java.util.Map;
import java.util.Optional;
import ro.upb.sasps.smarthome.contracts.MemberRole;

/** Operations on the members of the household; implemented by the database and its proxy. */
public interface HouseholdMembers {
  void add(String name, MemberRole role);

  void changeRole(String name, MemberRole role);

  boolean remove(String name);

  void transferOwnership(String newOwner);

  Optional<MemberRole> roleOf(String name);

  Map<String, MemberRole> members();
}

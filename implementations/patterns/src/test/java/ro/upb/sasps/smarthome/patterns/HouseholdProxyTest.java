package ro.upb.sasps.smarthome.patterns;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ro.upb.sasps.smarthome.contracts.MemberRole;

class HouseholdProxyTest {
  private static final Map<String, MemberRole> INITIAL =
      Map.of("ana", MemberRole.OWNER, "mihai", MemberRole.ADULT, "ioana", MemberRole.CHILD);

  private final FakeHouseholdMembers household = new FakeHouseholdMembers(INITIAL);

  @Test
  void anOwnerCanAddChangeAndRemoveMembers() {
    HouseholdMembers ana = new HouseholdProxy(household, "ana");

    ana.add("radu", MemberRole.ADULT);
    assertEquals(Optional.of(MemberRole.ADULT), household.roleOf("radu"));

    ana.changeRole("radu", MemberRole.CHILD);
    assertEquals(Optional.of(MemberRole.CHILD), household.roleOf("radu"));

    assertTrue(ana.remove("radu"));
    assertEquals(Optional.empty(), household.roleOf("radu"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"mihai", "ioana"})
  void aMemberWhoIsNotAnOwnerCannotChangeTheListAndNothingChanges(String requester) {
    HouseholdMembers member = new HouseholdProxy(household, requester);

    assertThrows(AccessDeniedException.class, () -> member.add("radu", MemberRole.ADULT));
    assertThrows(AccessDeniedException.class, () -> member.changeRole("ioana", MemberRole.OWNER));
    assertThrows(AccessDeniedException.class, () -> member.remove("ana"));
    assertThrows(AccessDeniedException.class, () -> member.transferOwnership(requester));

    assertEquals(INITIAL, household.members());
  }

  @ParameterizedTest
  @ValueSource(strings = {"ana", "mihai", "ioana"})
  void everyMemberCanReadTheList(String requester) {
    HouseholdMembers member = new HouseholdProxy(household, requester);

    assertEquals(INITIAL, member.members());
    assertEquals(Optional.of(MemberRole.OWNER), member.roleOf("ana"));
  }

  @Test
  void someoneWhoIsNotAMemberCannotReadOrChangeAnything() {
    HouseholdMembers stranger = new HouseholdProxy(household, "radu");

    assertThrows(AccessDeniedException.class, stranger::members);
    assertThrows(AccessDeniedException.class, () -> stranger.roleOf("ana"));
    assertThrows(AccessDeniedException.class, () -> stranger.add("radu", MemberRole.OWNER));

    assertEquals(INITIAL, household.members());
  }

  @Test
  void theRoleIsCheckedOnEveryCall() {
    HouseholdMembers ana = new HouseholdProxy(household, "ana");
    HouseholdMembers mihai = new HouseholdProxy(household, "mihai");

    ana.transferOwnership("mihai");

    assertThrows(AccessDeniedException.class, () -> ana.add("radu", MemberRole.ADULT));
    assertThrows(AccessDeniedException.class, () -> ana.transferOwnership("ana"));
    mihai.add("radu", MemberRole.ADULT);
    assertEquals(Optional.of(MemberRole.ADULT), household.roleOf("radu"));
  }

  @Test
  void aRemovedMemberLosesAccess() {
    HouseholdMembers ioana = new HouseholdProxy(household, "ioana");

    new HouseholdProxy(household, "ana").remove("ioana");

    assertThrows(AccessDeniedException.class, ioana::members);
  }

  @Test
  void deniedCallsOnARealHouseholdLeaveItUnchanged() {
    Household real = new Household();
    Map<String, MemberRole> before = real.members();

    assertThrows(
        AccessDeniedException.class, () -> new HouseholdProxy(real, "ioana").remove("ana"));
    assertThrows(
        AccessDeniedException.class,
        () -> new HouseholdProxy(real, "mihai").add("radu", MemberRole.OWNER));
    assertThrows(
        AccessDeniedException.class,
        () -> new HouseholdProxy(real, "ioana").transferOwnership("ioana"));

    assertEquals(before, real.members());
  }

  @Test
  void rejectsMissingTargetOrRequester() {
    assertThrows(NullPointerException.class, () -> new HouseholdProxy(null, "ana"));
    assertThrows(NullPointerException.class, () -> new HouseholdProxy(household, null));
  }
}

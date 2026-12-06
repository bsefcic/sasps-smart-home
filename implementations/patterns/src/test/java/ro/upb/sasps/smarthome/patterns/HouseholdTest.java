package ro.upb.sasps.smarthome.patterns;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import ro.upb.sasps.smarthome.contracts.MemberRole;

/** Every test gets its own household; there is no state shared between homes. */
class HouseholdTest {
  private final Household household = new Household();

  @Test
  void eachHouseholdIsASeparateDatabase() {
    Household other = new Household();
    other.add("radu", MemberRole.CHILD);

    assertEquals(Optional.of(MemberRole.CHILD), other.roleOf("radu"));
    assertEquals(Optional.empty(), household.roleOf("radu"));
  }

  @Test
  void startsWithThreeMembersInTheOrderTheyWereAdded() {
    assertEquals(
        Map.of("ana", MemberRole.OWNER, "mihai", MemberRole.ADULT, "ioana", MemberRole.CHILD),
        household.members());
    assertEquals(List.of("ana", "mihai", "ioana"), List.copyOf(household.members().keySet()));
  }

  @Test
  void returnsTheRoleOfKnownMembersOnly() {
    assertEquals(Optional.of(MemberRole.OWNER), household.roleOf("ana"));
    assertEquals(Optional.of(MemberRole.ADULT), household.roleOf("mihai"));
    assertEquals(Optional.of(MemberRole.CHILD), household.roleOf("ioana"));
    assertEquals(Optional.empty(), household.roleOf("radu2"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"Ana", "ANA", "aNa"})
  void findsMembersRegardlessOfLetterCase(String name) {
    assertEquals(Optional.of(MemberRole.OWNER), household.roleOf(name));
  }

  @Test
  void rejectsEveryChangeThatWouldLeaveAnythingOtherThanOneOwnerAndChangesNothing() {
    Map<String, MemberRole> before = household.members();

    assertThrows(IllegalArgumentException.class, () -> household.add("radu", MemberRole.OWNER));
    assertThrows(
        IllegalArgumentException.class, () -> household.changeRole("mihai", MemberRole.OWNER));
    assertThrows(
        IllegalArgumentException.class, () -> household.changeRole("ana", MemberRole.ADULT));
    assertThrows(IllegalArgumentException.class, () -> household.remove("ana"));
    assertThrows(IllegalArgumentException.class, () -> household.transferOwnership("radu"));

    assertEquals(before, household.members());
  }

  @Test
  void membersCannotBeModifiedThroughTheReturnedMap() {
    assertThrows(
        UnsupportedOperationException.class,
        () -> household.members().put("radu", MemberRole.OWNER));
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", "1ana", "ana maria", "ana_maria", "ana-maria", "ana-", "ana."})
  void rejectsInvalidNames(String name) {
    assertThrows(IllegalArgumentException.class, () -> household.roleOf(name));
  }

  @ParameterizedTest
  @ValueSource(strings = {"ștefan", "Δημήτρης", "Иван"})
  void rejectsNamesThatAreNotAscii(String name) {
    assertThrows(IllegalArgumentException.class, () -> household.roleOf(name));
  }

  @ParameterizedTest
  @ValueSource(strings = {"Radu", "ELENA", "stefan", "andrei", "radu2"})
  void acceptsAnAsciiLetterFollowedByLettersOrDigits(String name) {
    assertEquals(Optional.empty(), household.roleOf(name));
  }

  @Test
  void acceptsNamesUpTo64CharactersAndRejectsLongerOnes() {
    assertEquals(Optional.empty(), household.roleOf("a".repeat(64)));
    assertThrows(IllegalArgumentException.class, () -> household.roleOf("a".repeat(65)));
  }
}

package ro.upb.sasps.smarthome.contracts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class HouseholdContractTest {
  @ParameterizedTest
  @ValueSource(strings = {"ana", "Radu2", "ELENA", "a"})
  void memberNamesAreAsciiAndStoredInLowercase(String name) {
    assertEquals(name.toLowerCase(), ContractChecks.normalizeMemberName(name));
    assertEquals(name.toLowerCase(), new HouseholdMember(name, MemberRole.ADULT).name());
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(
      strings = {"", "1ana", "ana maria", "ana-maria", "ana_maria", "ana.", "ștefan", "Иван"})
  void rejectsInvalidMemberNames(String name) {
    assertThrows(IllegalArgumentException.class, () -> ContractChecks.normalizeMemberName(name));
    assertThrows(IllegalArgumentException.class, () -> new HouseholdMember(name, MemberRole.CHILD));
  }

  @Test
  void memberNamesHaveA64CharacterLimitAndARole() {
    String longest = "a".repeat(64);
    assertEquals(longest, new HouseholdMember(longest, MemberRole.ADULT).name());
    assertThrows(
        IllegalArgumentException.class, () -> new HouseholdMember(longest + "a", MemberRole.ADULT));
    assertThrows(NullPointerException.class, () -> new HouseholdMember("ana", null));
  }

  @Test
  void resultsListMembersOnlyOnSuccessAndCopyTheList() {
    List<HouseholdMember> members = new ArrayList<>();
    members.add(new HouseholdMember("ana", MemberRole.OWNER));
    HouseholdResult result = HouseholdResult.success(members);
    members.clear();

    assertEquals(List.of(new HouseholdMember("ana", MemberRole.OWNER)), result.members());
    assertThrows(UnsupportedOperationException.class, () -> result.members().clear());
    assertEquals(List.of(), HouseholdResult.failure(CommandResult.accessDenied("radu")).members());
    assertThrows(IllegalArgumentException.class, () -> HouseholdResult.success(List.of()));
    assertThrows(
        IllegalArgumentException.class, () -> HouseholdResult.failure(CommandResult.success()));
  }

  @Test
  void ownerRulesUseOneErrorCode() {
    assertEquals(ErrorCode.OWNER_CONSTRAINT, CommandResult.ownerRoleNotAssignable().code());
    assertEquals(ErrorCode.OWNER_CONSTRAINT, CommandResult.ownerIsFixed().code());
  }
}

package ro.upb.sasps.smarthome.acceptance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import ro.upb.sasps.smarthome.contracts.CommandResult;
import ro.upb.sasps.smarthome.contracts.HouseholdMember;
import ro.upb.sasps.smarthome.contracts.HouseholdResult;
import ro.upb.sasps.smarthome.contracts.MemberRole;
import ro.upb.sasps.smarthome.contracts.SmartHome;

class HouseholdAcceptanceTest {
  private static final String IMPLEMENTATIONS =
      "ro.upb.sasps.smarthome.acceptance.HomeAcceptanceTest#implementations";
  private static final List<HouseholdMember> INITIAL =
      List.of(
          member("ana", MemberRole.OWNER),
          member("mihai", MemberRole.ADULT),
          member("ioana", MemberRole.CHILD));

  private record Case(
      String name, Function<SmartHome, HouseholdResult> call, CommandResult error) {}

  @ParameterizedTest(name = "{0}: every member reads the initial list")
  @MethodSource(IMPLEMENTATIONS)
  void everyMemberReadsTheList(String variant, Supplier<SmartHome> factory) {
    SmartHome home = factory.get();
    for (String requester : List.of("ana", "mihai", "ioana", "MIHAI")) {
      assertEquals(HouseholdResult.success(INITIAL), home.members(requester), requester);
      assertEquals(
          HouseholdResult.success(List.of(member("ana", MemberRole.OWNER))),
          home.member(requester, "Ana"),
          requester);
    }
    assertEquals(
        HouseholdResult.failure(CommandResult.unknownMember("radu")), home.member("ioana", "radu"));
  }

  @ParameterizedTest(name = "{0}: the owner manages members and transfers ownership")
  @MethodSource(IMPLEMENTATIONS)
  void theOwnerManagesMembers(String variant, Supplier<SmartHome> factory) {
    SmartHome home = factory.get();

    assertEquals(
        HouseholdResult.success(list(INITIAL, member("radu2", MemberRole.CHILD))),
        home.addMember("Ana", member("Radu2", MemberRole.CHILD)));
    assertEquals(
        HouseholdResult.success(
            List.of(
                member("ana", MemberRole.OWNER),
                member("mihai", MemberRole.ADULT),
                member("ioana", MemberRole.ADULT),
                member("radu2", MemberRole.CHILD))),
        home.changeMemberRole("ana", member("ioana", MemberRole.ADULT)));
    assertEquals(
        HouseholdResult.success(
            List.of(
                member("ana", MemberRole.OWNER),
                member("mihai", MemberRole.ADULT),
                member("ioana", MemberRole.ADULT))),
        home.removeMember("ana", "radu2"));

    List<HouseholdMember> transferred =
        List.of(
            member("ana", MemberRole.ADULT),
            member("mihai", MemberRole.OWNER),
            member("ioana", MemberRole.ADULT));
    assertEquals(HouseholdResult.success(transferred), home.transferOwnership("ana", "mihai"));
    assertEquals(
        HouseholdResult.failure(CommandResult.accessDenied("ana")),
        home.addMember("ana", member("radu", MemberRole.CHILD)));
    assertEquals(HouseholdResult.success(transferred), home.transferOwnership("mihai", "mihai"));
    assertEquals(HouseholdResult.success(transferred), home.members("ana"));
  }

  @ParameterizedTest(name = "{0}: denied and invalid changes leave the members unchanged")
  @MethodSource(IMPLEMENTATIONS)
  void rejectsChangesWithoutEffects(String variant, Supplier<SmartHome> factory) {
    SmartHome home = factory.get();
    for (Case invalid : invalidChanges()) {
      assertEquals(
          HouseholdResult.failure(invalid.error()), invalid.call().apply(home), invalid.name());
      assertEquals(HouseholdResult.success(INITIAL), home.members("ana"), invalid.name());
    }
  }

  @ParameterizedTest(name = "{0}: homes do not share members")
  @MethodSource(IMPLEMENTATIONS)
  void homesHaveSeparateMembers(String variant, Supplier<SmartHome> factory) {
    SmartHome first = factory.get();
    SmartHome second = factory.get();

    first.addMember("ana", member("radu", MemberRole.CHILD));
    first.transferOwnership("ana", "mihai");

    assertEquals(HouseholdResult.success(INITIAL), second.members("ana"));
    assertEquals(HouseholdResult.success(INITIAL), factory.get().members("ioana"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "1ana", "ana-maria", "ștefan"})
  void rejectsInvalidNamesAtTheEngineBoundary(String name) {
    for (SmartHome home :
        List.of(
            new ro.upb.sasps.smarthome.baseline.BaselineHome(),
            new ro.upb.sasps.smarthome.patterns.PatternsHome())) {
      assertThrows(IllegalArgumentException.class, () -> home.members(name));
      assertThrows(IllegalArgumentException.class, () -> home.removeMember("ana", name));
      assertThrows(IllegalArgumentException.class, () -> home.transferOwnership("ana", name));
      assertEquals(HouseholdResult.success(INITIAL), home.members("ana"));
    }
  }

  private static List<Case> invalidChanges() {
    List<Case> cases = new ArrayList<>();
    for (String requester : List.of("mihai", "ioana", "radu")) {
      CommandResult denied = CommandResult.accessDenied(requester);
      cases.add(
          new Case(
              requester + " adds",
              home -> home.addMember(requester, member("elena", MemberRole.CHILD)),
              denied));
      cases.add(
          new Case(
              requester + " changes a role",
              home -> home.changeMemberRole(requester, member("ioana", MemberRole.ADULT)),
              denied));
      cases.add(
          new Case(requester + " removes", home -> home.removeMember(requester, "ioana"), denied));
      cases.add(
          new Case(
              requester + " transfers",
              home -> home.transferOwnership(requester, requester),
              denied));
      cases.add(
          new Case(
              requester + " breaks an owner rule",
              home -> home.removeMember(requester, "ana"),
              denied));
    }
    cases.add(
        new Case(
            "a stranger reads the list",
            home -> home.members("Radu"),
            CommandResult.accessDenied("radu")));
    cases.add(
        new Case(
            "a stranger reads a member",
            home -> home.member("radu", "ana"),
            CommandResult.accessDenied("radu")));
    cases.add(
        new Case(
            "adding an owner",
            home -> home.addMember("ana", member("radu", MemberRole.OWNER)),
            CommandResult.ownerRoleNotAssignable()));
    cases.add(
        new Case(
            "adding an existing name as owner",
            home -> home.addMember("ana", member("Mihai", MemberRole.OWNER)),
            CommandResult.ownerRoleNotAssignable()));
    cases.add(
        new Case(
            "adding an existing name",
            home -> home.addMember("ana", member("Mihai", MemberRole.CHILD)),
            CommandResult.memberExists("mihai")));
    cases.add(
        new Case(
            "promoting to owner",
            home -> home.changeMemberRole("ana", member("mihai", MemberRole.OWNER)),
            CommandResult.ownerRoleNotAssignable()));
    cases.add(
        new Case(
            "promoting an unknown member to owner",
            home -> home.changeMemberRole("ana", member("radu", MemberRole.OWNER)),
            CommandResult.ownerRoleNotAssignable()));
    cases.add(
        new Case(
            "changing the role of the owner",
            home -> home.changeMemberRole("ana", member("ana", MemberRole.ADULT)),
            CommandResult.ownerIsFixed()));
    cases.add(
        new Case(
            "changing the role of an unknown member",
            home -> home.changeMemberRole("ana", member("radu", MemberRole.ADULT)),
            CommandResult.unknownMember("radu")));
    cases.add(
        new Case(
            "removing the owner",
            home -> home.removeMember("ana", "ANA"),
            CommandResult.ownerIsFixed()));
    cases.add(
        new Case(
            "removing an unknown member",
            home -> home.removeMember("ana", "radu"),
            CommandResult.unknownMember("radu")));
    cases.add(
        new Case(
            "transferring to an unknown member",
            home -> home.transferOwnership("ana", "radu"),
            CommandResult.unknownMember("radu")));
    return cases;
  }

  private static HouseholdMember member(String name, MemberRole role) {
    return new HouseholdMember(name, role);
  }

  private static List<HouseholdMember> list(List<HouseholdMember> first, HouseholdMember last) {
    List<HouseholdMember> members = new ArrayList<>(first);
    members.add(last);
    return members;
  }
}

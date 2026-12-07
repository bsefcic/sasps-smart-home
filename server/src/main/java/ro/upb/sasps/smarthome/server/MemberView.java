package ro.upb.sasps.smarthome.server;

import java.util.List;
import java.util.Locale;
import ro.upb.sasps.smarthome.contracts.HouseholdMember;

public record MemberView(String name, String role) {
  static MemberView of(HouseholdMember member) {
    return new MemberView(member.name(), member.role().name().toLowerCase(Locale.ROOT));
  }

  static List<MemberView> of(List<HouseholdMember> members) {
    return members.stream().map(MemberView::of).toList();
  }

  public record ListResponse(boolean ok, List<MemberView> members) {}

  public record SingleResponse(boolean ok, MemberView member) {}
}

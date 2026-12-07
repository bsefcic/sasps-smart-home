package ro.upb.sasps.smarthome.server;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/household")
public final class HouseholdController {
  static final String MEMBER_HEADER = "X-Member";

  private final HomeSession session;
  private final RequestMapper mapper;

  public HouseholdController(HomeSession session, RequestMapper mapper) {
    this.session = session;
    this.mapper = mapper;
  }

  @GetMapping("/members")
  public MemberView.ListResponse members(
      @RequestHeader(name = MEMBER_HEADER, required = false) String member) {
    return session.members(mapper.requester(member));
  }

  @GetMapping("/members/{name}")
  public MemberView.SingleResponse member(
      @RequestHeader(name = MEMBER_HEADER, required = false) String member,
      @PathVariable("name") String name) {
    return session.member(mapper.requester(member), mapper.memberName(name));
  }

  @PostMapping(value = "/members", consumes = "application/json")
  public MemberView.ListResponse addMember(
      @RequestHeader(name = MEMBER_HEADER, required = false) String member,
      @RequestBody JsonNode body) {
    return session.addMember(mapper.requester(member), mapper.newMember(body));
  }

  @PutMapping(value = "/members/{name}", consumes = "application/json")
  public MemberView.ListResponse changeRole(
      @RequestHeader(name = MEMBER_HEADER, required = false) String member,
      @PathVariable("name") String name,
      @RequestBody JsonNode body) {
    return session.changeMemberRole(mapper.requester(member), mapper.roleChange(name, body));
  }

  @DeleteMapping("/members/{name}")
  public MemberView.ListResponse removeMember(
      @RequestHeader(name = MEMBER_HEADER, required = false) String member,
      @PathVariable("name") String name) {
    return session.removeMember(mapper.requester(member), mapper.memberName(name));
  }

  @PostMapping(value = "/owner", consumes = "application/json")
  public MemberView.ListResponse transferOwnership(
      @RequestHeader(name = MEMBER_HEADER, required = false) String member,
      @RequestBody JsonNode body) {
    return session.transferOwnership(mapper.requester(member), mapper.newOwner(body));
  }
}

package ro.upb.sasps.smarthome.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;

/** Household endpoints, run against a real server for each variant. */
abstract class HouseholdHttpContractTest {
  private static final String INITIAL =
      """
      [{"name":"ana","role":"owner"},{"name":"mihai","role":"adult"},
       {"name":"ioana","role":"child"}]""";

  @LocalServerPort int port;
  @Autowired ObjectMapper mapper;
  private final HttpClient client =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

  @ParameterizedTest
  @CsvSource({"ana", "mihai", "IOANA"})
  void everyMemberReadsTheListAndOneMember(String member) throws Exception {
    HttpResponse<String> list = send("GET", "/members", member, null);
    assertEquals(200, list.statusCode(), list.body());
    assertEquals(json("{\"ok\":true,\"members\":" + INITIAL + "}"), json(list));

    HttpResponse<String> one = send("GET", "/members/Mihai", member, null);
    assertEquals(200, one.statusCode(), one.body());
    assertEquals(
        json("{\"ok\":true,\"member\":{\"name\":\"mihai\",\"role\":\"adult\"}}"), json(one));
  }

  @Test
  void theHeaderIsIgnoredOutsideTheHouseholdEndpoints() throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/home"))
            .header(HouseholdController.MEMBER_HEADER, "not a member")
            .GET()
            .build();
    assertEquals(200, client.send(request, HttpResponse.BodyHandlers.ofString()).statusCode());
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      nullValues = "NONE",
      value = {
        "GET    | /members              | NONE    |                                   | 400 | INVALID_REQUEST",
        "GET    | /members              | 1ana    |                                   | 400 | INVALID_REQUEST",
        "GET    | /members              | ana-m   |                                   | 400 | INVALID_REQUEST",
        "GET    | /members/ana-m        | ana     |                                   | 400 | INVALID_REQUEST",
        "POST   | /members              | NONE    | {'name':'radu','role':'child'}    | 400 | INVALID_REQUEST",
        "POST   | /members              | ana     | {'name':'radu'}                   | 400 | INVALID_REQUEST",
        "POST   | /members              | ana     | {'name':'radu','role':'Owner'}    | 400 | INVALID_REQUEST",
        "POST   | /members              | ana     | {'name':'radu','role':'child','x':1} | 400 | INVALID_REQUEST",
        "POST   | /members              | ana     | {'name':'ana-m','role':'child'}   | 400 | INVALID_REQUEST",
        "POST   | /members              | ana     | {'name':5,'role':'child'}         | 400 | INVALID_REQUEST",
        "POST   | /members              | ana     | {                                 | 400 | INVALID_REQUEST",
        "POST   | /members              | mihai   | {'name':'radu','role':'boss'}     | 400 | INVALID_REQUEST",
        "PUT    | /members/ioana        | ana     | {'role':null}                     | 400 | INVALID_REQUEST",
        "POST   | /owner                | ana     | {}                                | 400 | INVALID_REQUEST",
        "DELETE | /members/ioana        | -ana    |                                   | 400 | INVALID_REQUEST",
        "GET    | /members              | radu    |                                   | 403 | ACCESS_DENIED",
        "GET    | /members/ana          | radu    |                                   | 403 | ACCESS_DENIED",
        "POST   | /members              | mihai   | {'name':'radu','role':'child'}    | 403 | ACCESS_DENIED",
        "PUT    | /members/ioana        | ioana   | {'role':'adult'}                  | 403 | ACCESS_DENIED",
        "DELETE | /members/ioana        | radu    |                                   | 403 | ACCESS_DENIED",
        "POST   | /owner                | mihai   | {'name':'mihai'}                  | 403 | ACCESS_DENIED",
        "DELETE | /members/ana          | mihai   |                                   | 403 | ACCESS_DENIED",
        "POST   | /members              | ana     | {'name':'radu','role':'owner'}    | 409 | OWNER_CONSTRAINT",
        "PUT    | /members/mihai        | ana     | {'role':'owner'}                  | 409 | OWNER_CONSTRAINT",
        "PUT    | /members/ana          | ana     | {'role':'adult'}                  | 409 | OWNER_CONSTRAINT",
        "DELETE | /members/ana          | ana     |                                   | 409 | OWNER_CONSTRAINT",
        "POST   | /members              | ana     | {'name':'Mihai','role':'child'}   | 409 | MEMBER_EXISTS",
        "GET    | /members/radu         | ioana   |                                   | 404 | UNKNOWN_MEMBER",
        "PUT    | /members/radu         | ana     | {'role':'adult'}                  | 404 | UNKNOWN_MEMBER",
        "DELETE | /members/radu         | ana     |                                   | 404 | UNKNOWN_MEMBER",
        "POST   | /owner                | ana     | {'name':'radu'}                   | 404 | UNKNOWN_MEMBER"
      })
  void rejectedRequestsLeaveTheMembersUnchanged(
      String method, String path, String member, String body, int status, String code)
      throws Exception {
    HttpResponse<String> response =
        send(method, path, member, body == null ? null : body.replace('\'', '"'));

    assertEquals(status, response.statusCode(), response.body());
    assertFalse(json(response).get("ok").booleanValue());
    assertEquals(code, json(response).get("error").get("code").textValue());
    assertFalse(json(response).has("members"));
    assertEquals(json(INITIAL), json(send("GET", "/members", "ana", null)).get("members"));
  }

  @Test
  @DirtiesContext(methodMode = DirtiesContext.MethodMode.AFTER_METHOD)
  void theOwnerManagesMembersAndTransfersOwnership() throws Exception {
    assertMembers(
        send("POST", "/members", "Ana", "{\"name\":\"Radu2\",\"role\":\"child\"}"),
        "[{'name':'ana','role':'owner'},{'name':'mihai','role':'adult'},"
            + "{'name':'ioana','role':'child'},{'name':'radu2','role':'child'}]");
    assertMembers(
        send("PUT", "/members/IOANA", "ana", "{\"role\":\"adult\"}"),
        "[{'name':'ana','role':'owner'},{'name':'mihai','role':'adult'},"
            + "{'name':'ioana','role':'adult'},{'name':'radu2','role':'child'}]");
    assertMembers(
        send("DELETE", "/members/radu2", "ana", null),
        "[{'name':'ana','role':'owner'},{'name':'mihai','role':'adult'},"
            + "{'name':'ioana','role':'adult'}]");
    assertMembers(
        send("POST", "/owner", "ana", "{\"name\":\"mihai\"}"),
        "[{'name':'ana','role':'adult'},{'name':'mihai','role':'owner'},"
            + "{'name':'ioana','role':'adult'}]");

    HttpResponse<String> denied = send("DELETE", "/members/ioana", "ana", null);
    assertEquals(403, denied.statusCode(), denied.body());
    assertMembers(
        send("DELETE", "/members/ioana", "mihai", null),
        "[{'name':'ana','role':'adult'},{'name':'mihai','role':'owner'}]");
  }

  @Test
  void allowsTheMemberHeaderAndMethodsForTheReactOrigin() throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder(uri("/members/ioana"))
            .header("Origin", "http://localhost:5173")
            .header("Access-Control-Request-Method", "PUT")
            .header("Access-Control-Request-Headers", "content-type,x-member")
            .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
            .build();
    HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

    assertEquals(200, response.statusCode());
    String headers =
        response.headers().firstValue("Access-Control-Allow-Headers").orElseThrow().toLowerCase();
    assertTrue(headers.contains("x-member"), headers);
  }

  private void assertMembers(HttpResponse<String> response, String members) throws Exception {
    assertEquals(200, response.statusCode(), response.body());
    assertEquals(
        json("{\"ok\":true,\"members\":" + members.replace('\'', '"') + "}"), json(response));
  }

  private URI uri(String path) {
    return URI.create("http://127.0.0.1:" + port + "/api/v1/household" + path);
  }

  private HttpResponse<String> send(String method, String path, String member, String body)
      throws Exception {
    HttpRequest.Builder request = HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(10));
    if (member != null) {
      request.header(HouseholdController.MEMBER_HEADER, member);
    }
    if (body == null) {
      request.method(method, HttpRequest.BodyPublishers.noBody());
    } else {
      request
          .header("Content-Type", "application/json")
          .method(method, HttpRequest.BodyPublishers.ofString(body));
    }
    return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  private JsonNode json(HttpResponse<String> response) throws Exception {
    return mapper.readTree(response.body());
  }

  private JsonNode json(String text) throws Exception {
    return mapper.readTree(text);
  }
}

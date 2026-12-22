package ro.upb.sasps.smarthome.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class FinalHttpTest {
  @LocalServerPort int port;
  @Autowired ObjectMapper mapper;
  private final HttpClient client =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

  private void select() throws Exception {
    var response = post("/automation/temperature-mode", "{\"mode\":\"night\"}");
    assertEquals(200, response.statusCode(), response.body());
    assertEquals(mapper.readTree("{\"ok\":true,\"mode\":\"night\"}"), json(response));
  }

  private void read(double value, int count, double target) throws Exception {
    var response =
        post(
            "/sensors/temperature",
            "{\"sensorId\":\"living-temperature\",\"temperature\":" + value + "}");
    assertEquals(200, response.statusCode());
    var body = json(response);
    assertTrue(body.path("ok").asBoolean());
    assertEquals(count, body.path("executedCommands").asInt(-1));
    var snapshot = body.get("snapshot");
    assertEquals(snapshot, json(get("/home")));
    assertEquals(
        target, device(snapshot, "living-thermostat").get("targetTemperature").doubleValue());
    assertEquals(
        20.0, device(snapshot, "bedroom-thermostat").get("targetTemperature").doubleValue());
    assertFalse(device(snapshot, "living-light").get("power").booleanValue());
  }

  @Test
  void boundaries() throws Exception {
    var before = json(get("/home"));
    select();
    assertEquals(before, json(get("/home")));
    read(19.0, 0, 20);
    read(18.9, 1, 19.5);
    read(18.9, 1, 19.5);
    read(19.1, 0, 19.5);
  }

  @Test
  void invalidSelectionsPreserveMode() throws Exception {
    select();
    for (String body :
        new String[] {
          "{\"mode\":\"NIGHT\"}",
          "{\"mode\":\"eco\",\"extra\":1}",
          "{\"mode\":\"night\",\"extra\":1}",
          "{\"mode\":null}"
        }) {
      assertError(post("/automation/temperature-mode", body), 400, "INVALID_REQUEST", null);
      read(18, 1, 19.5);
    }
  }

  @Test
  void windowProtection() throws Exception {
    select();
    assertEquals(
        200,
        post("/sensors/window", "{\"sensorId\":\"living-window\",\"open\":true}").statusCode());
    read(16, 0, 10);
    assertEquals(
        200,
        post("/sensors/window", "{\"sensorId\":\"living-window\",\"open\":false}").statusCode());
    read(19, 0, 10);
    read(16, 1, 19.5);
  }

  private void assertError(
      HttpResponse<String> response, int status, String code, Integer expectedCommandIndex)
      throws Exception {
    assertEquals(status, response.statusCode(), response.body());
    JsonNode body = json(response);
    assertFalse(body.get("ok").booleanValue());
    assertEquals(code, body.get("error").get("code").textValue());
    if (expectedCommandIndex == null) {
      assertNull(body.get("error").get("commandIndex"));
    } else {
      assertEquals(expectedCommandIndex, body.get("error").get("commandIndex").intValue());
    }
  }

  private JsonNode device(JsonNode snapshot, String id) {
    for (JsonNode device : snapshot.get("devices")) {
      if (id.equals(device.get("id").textValue())) {
        return device;
      }
    }
    throw new AssertionError("Missing device in snapshot: " + id);
  }

  private JsonNode json(HttpResponse<String> response) throws Exception {
    return mapper.readTree(response.body());
  }

  private HttpResponse<String> get(String path) throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1" + path))
            .GET()
            .build();
    return client.send(request, HttpResponse.BodyHandlers.ofString());
  }

  private HttpResponse<String> post(String path, String jsonBody) throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1" + path))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
            .build();
    return client.send(request, HttpResponse.BodyHandlers.ofString());
  }
}

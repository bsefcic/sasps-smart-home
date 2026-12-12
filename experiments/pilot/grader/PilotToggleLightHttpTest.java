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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class PilotToggleLightHttpTest {
  @LocalServerPort int port;
  @Autowired ObjectMapper mapper;
  private final HttpClient client =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

  @Test
  void togglesLightBackAndForthAndUpdatesSnapshot() throws Exception {
    assertFalse(device(json(get("/home")), "living-light").get("power").booleanValue());

    HttpResponse<String> first =
        post("/commands", "{\"type\":\"toggle-light\",\"deviceId\":\"living-light\"}");
    assertEquals(200, first.statusCode(), first.body());
    JsonNode firstBody = json(first);
    assertTrue(firstBody.get("ok").booleanValue());
    assertEquals(1, firstBody.get("executedCommands").intValue());
    assertTrue(device(firstBody.get("snapshot"), "living-light").get("power").booleanValue());
    assertTrue(device(json(get("/home")), "living-light").get("power").booleanValue());
    assertEquals(
        20.0, device(json(get("/home")), "living-thermostat").get("targetTemperature").doubleValue());

    HttpResponse<String> second =
        post("/commands", "{\"type\":\"toggle-light\",\"deviceId\":\"living-light\"}");
    assertEquals(200, second.statusCode(), second.body());
    JsonNode secondBody = json(second);
    assertTrue(secondBody.get("ok").booleanValue());
    assertEquals(1, secondBody.get("executedCommands").intValue());
    assertFalse(device(secondBody.get("snapshot"), "living-light").get("power").booleanValue());
    assertFalse(device(json(get("/home")), "living-light").get("power").booleanValue());
  }

  @Test
  void interoperatesWithSetLightPowerAndMotionSensor() throws Exception {
    assertEquals(
        200,
        post("/commands", "{\"type\":\"set-light-power\",\"deviceId\":\"living-light\",\"power\":true}")
            .statusCode());
    HttpResponse<String> toggledOff =
        post("/commands", "{\"type\":\"toggle-light\",\"deviceId\":\"living-light\"}");
    assertEquals(200, toggledOff.statusCode(), toggledOff.body());
    assertFalse(device(json(toggledOff).get("snapshot"), "living-light").get("power").booleanValue());

    assertEquals(
        200,
        post("/sensors/motion", "{\"sensorId\":\"living-motion\",\"motion\":true}").statusCode());
    assertTrue(device(json(get("/home")), "living-light").get("power").booleanValue());

    HttpResponse<String> toggledAfterMotion =
        post("/commands", "{\"type\":\"toggle-light\",\"deviceId\":\"living-light\"}");
    assertEquals(200, toggledAfterMotion.statusCode(), toggledAfterMotion.body());
    assertFalse(
        device(json(toggledAfterMotion).get("snapshot"), "living-light")
            .get("power")
            .booleanValue());
  }

  @Test
  void unknownDeviceReturns404WithoutSideEffects() throws Exception {
    assertEquals(
        200,
        post("/commands", "{\"type\":\"toggle-light\",\"deviceId\":\"living-light\"}")
            .statusCode());
    String before = get("/home").body();

    HttpResponse<String> response =
        post("/commands", "{\"type\":\"toggle-light\",\"deviceId\":\"kitchen-light\"}");
    assertError(response, 404, "UNKNOWN_DEVICE", null);
    assertEquals(before, get("/home").body());
  }

  @ParameterizedTest
  @ValueSource(strings = {"living-thermostat", "bedroom-thermostat"})
  void incompatibleDeviceReturns422WithoutSideEffects(String deviceId) throws Exception {
    String before = get("/home").body();

    HttpResponse<String> response =
        post("/commands", "{\"type\":\"toggle-light\",\"deviceId\":\"" + deviceId + "\"}");
    assertError(response, 422, "INCOMPATIBLE_DEVICE", null);
    assertEquals(before, get("/home").body());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"type\":\"toggle-light\"}",
        "{\"type\":\"toggle-light\",\"deviceId\":null}",
        "{\"type\":\"toggle-light\",\"deviceId\":123}",
        "{\"type\":\"toggle-light\",\"deviceId\":\"Bad id\"}",
        "{\"type\":\"toggle-light\",\"deviceId\":\"living-light\",\"power\":true}"
      })
  void malformedTogglePayloadReturns400WithoutSideEffects(String payload) throws Exception {
    String before = get("/home").body();

    HttpResponse<String> response = post("/commands", payload);
    assertError(response, 400, "INVALID_REQUEST", null);
    assertEquals(before, get("/home").body());
  }

  @Test
  void flatSceneExecutesToggleInOrder() throws Exception {
    String scene =
        """
        {
          "name": "evening",
          "commands": [
            {"type": "toggle-light", "deviceId": "living-light"},
            {"type": "set-target-temperature", "deviceId": "living-thermostat", "temperature": 22.5},
            {"type": "toggle-light", "deviceId": "living-light"}
          ]
        }
        """;
    HttpResponse<String> response = post("/scenes/execute", scene);
    assertEquals(200, response.statusCode(), response.body());
    JsonNode body = json(response);
    assertTrue(body.get("ok").booleanValue());
    assertEquals(3, body.get("executedCommands").intValue());
    assertFalse(device(body.get("snapshot"), "living-light").get("power").booleanValue());
    assertEquals(
        22.5,
        device(body.get("snapshot"), "living-thermostat").get("targetTemperature").doubleValue());
  }

  @Test
  void flatSceneValidationFailurePreventsEarlierToggleFromExecuting() throws Exception {
    String before = get("/home").body();
    String scene =
        """
        {
          "name": "invalid-toggle-scene",
          "commands": [
            {"type": "toggle-light", "deviceId": "living-light"},
            {"type": "toggle-light", "deviceId": "living-thermostat"}
          ]
        }
        """;
    HttpResponse<String> response = post("/scenes/execute", scene);
    assertError(response, 422, "INCOMPATIBLE_DEVICE", 1);
    assertEquals(before, get("/home").body());
  }

  @Test
  void nestedSceneExecutesReusedToggleSubsceneAndReportsCommandPathOnError() throws Exception {
    String validNested =
        """
        {
          "name": "nested-toggle",
          "commands": [
            {"type": "scene-ref", "sceneId": "flip"},
            {"type": "set-target-temperature", "deviceId": "bedroom-thermostat", "temperature": 19.0},
            {"type": "scene-ref", "sceneId": "flip"}
          ],
          "scenes": {
            "flip": {
              "commands": [
                {"type": "toggle-light", "deviceId": "living-light"}
              ]
            }
          }
        }
        """;
    HttpResponse<String> first = post("/scenes/execute", validNested);
    assertEquals(200, first.statusCode(), first.body());
    JsonNode body = json(first);
    assertTrue(body.get("ok").booleanValue());
    assertEquals(3, body.get("executedCommands").intValue());
    assertFalse(device(body.get("snapshot"), "living-light").get("power").booleanValue());
    assertEquals(
        19.0,
        device(body.get("snapshot"), "bedroom-thermostat").get("targetTemperature").doubleValue());

    String beforeInvalid = get("/home").body();
    String invalidNested =
        """
        {
          "name": "invalid-nested-toggle",
          "commands": [
            {"type": "toggle-light", "deviceId": "living-light"},
            {"type": "scene-ref", "sceneId": "bad"}
          ],
          "scenes": {
            "bad": {
              "commands": [
                {"type": "toggle-light", "deviceId": "missing-light"}
              ]
            }
          }
        }
        """;
    HttpResponse<String> invalid = post("/scenes/execute", invalidNested);
    assertEquals(404, invalid.statusCode(), invalid.body());
    JsonNode errorBody = json(invalid);
    assertFalse(errorBody.get("ok").booleanValue());
    assertEquals("UNKNOWN_DEVICE", errorBody.get("error").get("code").textValue());
    assertNull(errorBody.get("error").get("commandIndex"));
    assertEquals(mapper.readTree("[1, 0]"), errorBody.get("error").get("commandPath"));
    assertEquals(beforeInvalid, get("/home").body());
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

package ro.upb.sasps.smarthome.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ClassPathResource;

abstract class HttpContractTest {
  private static final String TEMPERATURE_MODE_PATH = "/automation/temperature-mode";
  private static final String TEMPERATURE_READING_PATH = "/sensors/temperature";
  private static final String WINDOW_READING_PATH = "/sensors/window";
  private static final String QUIET_MODE_PATH = "/automation/quiet-mode";

  @LocalServerPort int port;
  @Autowired ObjectMapper mapper;
  private final HttpClient client =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

  @BeforeEach
  void resetDevices() throws Exception {
    assertEquals(200, post("/commands", light(false)).statusCode());
    assertEquals(200, post("/commands", temperature("living-thermostat", 20)).statusCode());
    assertEquals(200, post("/commands", temperature("bedroom-thermostat", 20)).statusCode());
    assertEquals(200, post("/sensors/motion", motion("living-motion", false)).statusCode());
    assertEquals(
        200,
        post(WINDOW_READING_PATH, "{\"sensorId\":\"living-window\",\"open\":false}").statusCode());
    assertEquals(200, post(QUIET_MODE_PATH, "{\"enabled\":false}").statusCode());
    assertEquals(200, post(TEMPERATURE_MODE_PATH, "{\"mode\":\"comfort\"}").statusCode());
  }

  @Test
  void windowSafetyAndQuietModeSuppressConflictingAutomations() throws Exception {
    HttpResponse<String> opened =
        post(WINDOW_READING_PATH, "{\"sensorId\":\"living-window\",\"open\":true}");
    assertEquals(200, opened.statusCode(), opened.body());
    assertEquals(1, json(opened).get("executedCommands").intValue());
    assertEquals(
        10.0,
        device(json(opened).get("snapshot"), "living-thermostat")
            .get("targetTemperature")
            .doubleValue());

    // Repeated open reading does not re-execute the command.
    HttpResponse<String> repeatedOpen =
        post(WINDOW_READING_PATH, "{\"sensorId\":\"living-window\",\"open\":true}");
    assertEquals(200, repeatedOpen.statusCode(), repeatedOpen.body());
    assertEquals(0, json(repeatedOpen).get("executedCommands").intValue());

    // Temperature reading is suppressed while window is open.
    assertTemperatureReading("16.0", 0, 10.0);

    // Invalid window and quiet-mode requests preserve constraints and state.
    assertError(
        post(WINDOW_READING_PATH, "{\"sensorId\":\"living-window\",\"open\":\"true\"}"),
        400,
        "INVALID_REQUEST");
    assertError(
        post(WINDOW_READING_PATH, "{\"sensorId\":\"missing\",\"open\":false}"),
        404,
        "UNKNOWN_DEVICE");
    assertError(post(QUIET_MODE_PATH, "{\"enabled\":\"yes\"}"), 400, "INVALID_REQUEST");
    assertTemperatureReading("16.0", 0, 10.0);

    // Closing the window releases SAFETY; temperature automation runs again.
    HttpResponse<String> closed =
        post(WINDOW_READING_PATH, "{\"sensorId\":\"living-window\",\"open\":false}");
    assertEquals(200, closed.statusCode(), closed.body());
    assertEquals(0, json(closed).get("executedCommands").intValue());
    assertTemperatureReading("16.0", 1, 22.0);

    // Quiet mode suppresses motion light automation until disabled.
    HttpResponse<String> quietOn = post(QUIET_MODE_PATH, "{\"enabled\":true}");
    assertEquals(200, quietOn.statusCode(), quietOn.body());
    assertTrue(json(quietOn).get("enabled").booleanValue());
    HttpResponse<String> motionInQuiet = post("/sensors/motion", motion("living-motion", true));
    assertEquals(200, motionInQuiet.statusCode(), motionInQuiet.body());
    assertFalse(
        device(json(motionInQuiet).get("snapshot"), "living-light").get("power").booleanValue());

    assertEquals(200, post("/sensors/motion", motion("living-motion", false)).statusCode());
    HttpResponse<String> quietOff = post(QUIET_MODE_PATH, "{\"enabled\":false}");
    assertEquals(200, quietOff.statusCode(), quietOff.body());
    assertFalse(json(quietOff).get("enabled").booleanValue());
    HttpResponse<String> motionAfterQuiet = post("/sensors/motion", motion("living-motion", true));
    assertEquals(200, motionAfterQuiet.statusCode(), motionAfterQuiet.body());
    assertTrue(
        device(json(motionAfterQuiet).get("snapshot"), "living-light").get("power").booleanValue());
  }

  @Test
  void motionReportedThroughTheApiTurnsOnTheLightOnce() throws Exception {
    HttpResponse<String> response = post("/sensors/motion", motion("living-motion", true));

    assertEquals(200, response.statusCode(), response.body());
    assertTrue(json(response).get("ok").booleanValue());
    assertEquals(1, json(response).get("executedCommands").intValue());
    assertTrue(device(json(get("/home")), "living-light").get("power").booleanValue());

    assertEquals(200, post("/commands", light(false)).statusCode());
    response = post("/sensors/motion", motion("living-motion", true));
    assertEquals(200, response.statusCode(), response.body());
    assertEquals(1, json(response).get("executedCommands").intValue());
    assertEquals(json(get("/home")), json(response).get("snapshot"));
    assertFalse(device(json(get("/home")), "living-light").get("power").booleanValue());
  }

  @Test
  void unknownSensorIs404WithoutChangingState() throws Exception {
    String before = get("/home").body();

    assertError(post("/sensors/motion", motion("missing", true)), 404, "UNKNOWN_DEVICE");
    assertEquals(before, get("/home").body());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"sensorId\":\"living-motion\"}",
        "{\"sensorId\":\"living-motion\",\"motion\":\"true\"}",
        "{\"sensorId\":\"Bad id\",\"motion\":true}",
        "{\"sensorId\":\"living-motion\",\"motion\":true,\"extra\":1}"
      })
  void invalidMotionReadingIs400WithoutChangingState(String payload) throws Exception {
    String before = get("/home").body();

    assertError(post("/sensors/motion", payload), 400, "INVALID_REQUEST");
    assertEquals(before, get("/home").body());
  }

  @Test
  void temperatureModesApplyDifferentTargetsAndLeaveOtherDevicesAlone() throws Exception {
    assertTemperatureMode("comfort");
    assertTemperatureReading("21.0", 0, 20.0);
    assertTemperatureReading("16.0", 1, 22.0);

    JsonNode beforeSwitch = json(get("/home"));
    assertTemperatureMode("eco");
    assertEquals(beforeSwitch, json(get("/home")));
    assertTemperatureReading("16.000", 1, 18.0);
    assertTemperatureReading("16.0", 1, 18.0);
    assertTemperatureReading("17.0", 0, 18.0);

    assertEquals(200, post("/commands", temperature("living-thermostat", 24)).statusCode());
    assertTemperatureReading("35.0", 0, 24.0);
    assertTemperatureMode("comfort");
    assertTemperatureReading("5.0", 1, 22.0);
  }

  @Test
  void rejectsMalformedTemperatureRequestsAndKeepsTheActiveMode() throws Exception {
    assertTemperatureMode("eco");
    JsonNode before = json(get("/home"));
    for (String request :
        List.of(
            "{}",
            "{\"mode\":\"invalid\"}",
            "{\"mode\":\"ECO\"}",
            "{\"mode\":null}",
            "{\"mode\":2}",
            "{\"mode\":\"comfort\",\"extra\":1}")) {
      assertError(post(TEMPERATURE_MODE_PATH, request), 400, "INVALID_REQUEST");
    }

    for (String request :
        List.of(
            "{",
            "{\"temperature\":16.0}",
            "{\"sensorId\":\"bad id\",\"temperature\":16.0}",
            "{\"sensorId\":\"living-temperature\",\"temperature\":\"16.0\"}",
            "{\"sensorId\":\"living-temperature\",\"temperature\":null}",
            "{\"sensorId\":\"living-temperature\",\"temperature\":16.0,\"temperature\":17.0}",
            "{\"sensorId\":\"living-temperature\",\"temperature\":16.0} {}")) {
      assertError(post(TEMPERATURE_READING_PATH, request), 400, "INVALID_REQUEST");
    }
    assertError(
        post(TEMPERATURE_READING_PATH, "{\"sensorId\":\"missing\",\"temperature\":16.0}"),
        404,
        "UNKNOWN_DEVICE");
    assertError(
        post(TEMPERATURE_READING_PATH, "{\"sensorId\":\"missing\",\"temperature\":16.25}"),
        422,
        "INVALID_TEMPERATURE");
    assertEquals(before, json(get("/home")));
    assertTemperatureReading("16", 1, 18.0);
  }

  @ParameterizedTest
  @ValueSource(strings = {"4.9", "35.1", "16.25", "16.00000000000000001", "1e309"})
  void rejectsOutOfRangeOrOverPreciseTemperatureReadings(String temperature) throws Exception {
    JsonNode before = json(get("/home"));
    assertError(
        post(TEMPERATURE_READING_PATH, temperatureReading(temperature)),
        422,
        "INVALID_TEMPERATURE");
    assertEquals(before, json(get("/home")));
  }

  private void assertTemperatureMode(String mode) throws Exception {
    HttpResponse<String> response = post(TEMPERATURE_MODE_PATH, "{\"mode\":\"" + mode + "\"}");
    assertEquals(200, response.statusCode(), response.body());
    assertEquals(mapper.readTree("{\"ok\":true,\"mode\":\"" + mode + "\"}"), json(response));
  }

  private void assertTemperatureReading(String temperature, int count, double target)
      throws Exception {
    HttpResponse<String> response = post(TEMPERATURE_READING_PATH, temperatureReading(temperature));
    assertEquals(200, response.statusCode(), response.body());
    JsonNode result = json(response);
    assertTrue(result.get("ok").booleanValue());
    assertEquals(count, result.get("executedCommands").intValue());
    JsonNode snapshot = result.get("snapshot");
    assertEquals(json(get("/home")), snapshot);
    assertEquals(3, snapshot.get("devices").size());
    assertEquals(
        20.0, device(snapshot, "bedroom-thermostat").get("targetTemperature").doubleValue());
    assertFalse(device(snapshot, "living-light").get("power").booleanValue());
    assertEquals(
        target, device(snapshot, "living-thermostat").get("targetTemperature").doubleValue());
  }

  private static String temperatureReading(String temperature) {
    return "{\"sensorId\":\"living-temperature\",\"temperature\":" + temperature + "}";
  }

  @Test
  void exposesHealthAndTheReferenceInventory() throws Exception {
    HttpResponse<String> health = get("/health");
    assertEquals(200, health.statusCode());
    assertEquals(mapper.readTree("{\"status\":\"UP\"}"), json(health));
    HttpResponse<String> home = get("/home");
    assertEquals(200, home.statusCode());
    assertEquals(mapper.readTree(fixture("responses/s1-initial-home.json")), json(home));
  }

  @ParameterizedTest
  @CsvSource({
    "commands/light-on.json, /commands, false, 1, true, 20.0, 20.0",
    "commands/light-off.json, /commands, true, 1, false, 20.0, 20.0",
    "commands/temperature-22.json, /commands, true, 1, true, 22.0, 20.0",
    "commands/temperature-vendor-b-22-1.json, /commands, true, 1, true, 20.0, 22.1",
    "scenes/leave-home.json, /scenes/execute, true, 2, false, 18.0, 20.0",
    "scenes/evening.json, /scenes/execute, false, 3, true, 23.0, 20.0"
  })
  void executesReferenceFixtures(
      String file,
      String path,
      boolean initialPower,
      int count,
      boolean power,
      double livingTemperature,
      double bedroomTemperature)
      throws Exception {
    if (initialPower) {
      assertEquals(200, post("/commands", fixture("commands/light-on.json")).statusCode());
    }
    HttpResponse<String> response = post(path, fixture(file));
    assertEquals(200, response.statusCode(), response.body());
    JsonNode expected = mapper.readTree(fixture("responses/s1-initial-home.json"));
    ((ObjectNode) device(expected, "bedroom-thermostat"))
        .put("targetTemperature", BigDecimal.valueOf(bedroomTemperature));
    ((ObjectNode) device(expected, "living-light")).put("power", power);
    ((ObjectNode) device(expected, "living-thermostat"))
        .put("targetTemperature", BigDecimal.valueOf(livingTemperature));
    assertEquals(
        mapper
            .createObjectNode()
            .put("ok", true)
            .put("executedCommands", count)
            .set("snapshot", expected),
        json(response));
    assertEquals(expected, json(get("/home")));
  }

  @ParameterizedTest
  @CsvSource({
    "errors/unknown-device.json, /commands, 404, UNKNOWN_DEVICE,",
    "errors/incompatible-device.json, /commands, 422, INCOMPATIBLE_DEVICE,",
    "errors/invalid-temperature.json, /commands, 422, INVALID_TEMPERATURE,",
    "errors/invalid-precision.json, /commands, 422, INVALID_TEMPERATURE,",
    "errors/missing-power.json, /commands, 400, INVALID_REQUEST,",
    "errors/empty-scene.json, /scenes/execute, 400, INVALID_SCENE,",
    "scenes/invalid-middle.json, /scenes/execute, 422, INVALID_TEMPERATURE, 1",
    "scenes/unknown-device-after-valid.json, /scenes/execute, 404, UNKNOWN_DEVICE, 2",
    "scenes/incompatible-device-after-valid.json, /scenes/execute, 422, INCOMPATIBLE_DEVICE, 1",
    "scenes/missing-power-after-valid.json, /scenes/execute, 400, INVALID_REQUEST, 1"
  })
  void rejectsReferenceFixturesWithoutChangingState(
      String file, String path, int status, String code, Integer commandIndex) throws Exception {
    JsonNode before = json(get("/home"));
    HttpResponse<String> response = post(path, fixture(file));
    assertError(response, status, code);
    JsonNode body = json(response);
    assertFalse(body.has("snapshot"));
    assertFalse(body.has("executedCommands"));
    JsonNode index = body.get("error").get("commandIndex");
    if (commandIndex == null) {
      assertNull(index);
    } else {
      assertEquals(mapper.getNodeFactory().numberNode(commandIndex.intValue()), index);
    }
    assertEquals(before, json(get("/home")));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "null",
        "[]",
        "{}",
        "{",
        "{\"type\":\"set-light-power\",\"deviceId\":\"living-light\"}",
        "{\"type\":\"set-light-power\",\"deviceId\":\"living-light\",\"power\":\"true\"}",
        "{\"type\":\"set-light-power\",\"deviceId\":\"living-light\",\"power\":null}",
        "{\"type\":\"set-light-power\",\"deviceId\":\"living-light\",\"power\":true,\"extra\":1}",
        "{\"type\":\"set-light-power\",\"deviceId\":\"living-light\",\"power\":true,\"power\":false}",
        "{\"type\":\"set-light-power\",\"deviceId\":\"living-light\",\"power\":true} {}"
      })
  void rejectsMalformedOrWrongShapeWithoutMutating(String payload) throws Exception {
    String before = get("/home").body();
    assertError(post("/commands", payload), 400, "INVALID_REQUEST");
    assertEquals(before, get("/home").body());
  }

  @Test
  void rejectsUnknownCommandType() throws Exception {
    assertError(
        post("/commands", "{\"type\":\"fly\",\"deviceId\":\"living-light\"}"),
        400,
        "INVALID_COMMAND");
  }

  @ParameterizedTest
  @ValueSource(strings = {"100", "4.9", "35.1", "22.25", "22.00000000000000001", "1e309", "-1e309"})
  void invalidTemperatureIs422(String temperature) throws Exception {
    String before = get("/home").body();
    for (String thermostatId : List.of("living-thermostat", "bedroom-thermostat")) {
      assertError(
          post(
              "/commands",
              "{\"type\":\"set-target-temperature\",\"deviceId\":\""
                  + thermostatId
                  + "\",\"temperature\":"
                  + temperature
                  + "}"),
          422,
          "INVALID_TEMPERATURE");
      assertEquals(before, get("/home").body());
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"NaN", "Infinity", "-Infinity"})
  void rejectsNonJsonNumbersAndNumericStrings(String token) throws Exception {
    String before = get("/home").body();
    for (String value : List.of(token, "\"" + token + "\"")) {
      String payload =
          "{\"type\":\"set-target-temperature\",\"deviceId\":\"living-thermostat\",\"temperature\":"
              + value
              + "}";
      assertError(post("/commands", payload), 400, "INVALID_REQUEST");
      assertEquals(before, get("/home").body());
    }
  }

  @ParameterizedTest
  @CsvSource({
    "living-thermostat, bedroom-thermostat, 5.0",
    "living-thermostat, bedroom-thermostat, 35.0",
    "living-thermostat, bedroom-thermostat, 22.1",
    "bedroom-thermostat, living-thermostat, 5.0",
    "bedroom-thermostat, living-thermostat, 35.0",
    "bedroom-thermostat, living-thermostat, 22.1"
  })
  void temperaturePersistsAcrossRequestsAndIsolatesThermostats(
      String targetId, String otherId, double value) throws Exception {
    for (int repeat = 0; repeat < 2; repeat++) {
      HttpResponse<String> response = post("/commands", temperature(targetId, value));
      assertEquals(200, response.statusCode());
      assertTrue(json(response).get("ok").booleanValue());
      assertEquals(1, json(response).get("executedCommands").intValue());
      assertEquals(
          value,
          device(json(response).get("snapshot"), targetId).get("targetTemperature").doubleValue());
      assertEquals(
          20.0,
          device(json(response).get("snapshot"), otherId).get("targetTemperature").doubleValue());
      JsonNode home = json(get("/home"));
      assertEquals(value, device(home, targetId).get("targetTemperature").doubleValue());
      assertEquals(20.0, device(home, otherId).get("targetTemperature").doubleValue());
    }
  }

  @Test
  void inventoryErrorsDoNotMutateState() throws Exception {
    post("/commands", light(true));
    post("/commands", temperature("living-thermostat", 22.1));
    post("/commands", temperature("bedroom-thermostat", 19.5));
    String before = get("/home").body();
    assertError(post("/commands", temperature("missing", 22)), 404, "UNKNOWN_DEVICE");
    assertEquals(before, get("/home").body());
    assertError(post("/commands", temperature("living-light", 22)), 422, "INCOMPATIBLE_DEVICE");
    assertEquals(before, get("/home").body());
    assertError(
        post("/commands", light(true).replace("living-light", "living-thermostat")),
        422,
        "INCOMPATIBLE_DEVICE");
    assertEquals(before, get("/home").body());
    assertError(
        post("/commands", light(true).replace("living-light", "bedroom-thermostat")),
        422,
        "INCOMPATIBLE_DEVICE");
    assertEquals(before, get("/home").body());
  }

  @Test
  void executesMixedScenesInOrderAndReturnsFinalSnapshot() throws Exception {
    String payload =
        "{\"name\":\"leave-home\",\"commands\":["
            + light(true)
            + ","
            + temperature("living-thermostat", 22.1)
            + ","
            + light(false)
            + ","
            + temperature("living-thermostat", 18)
            + "]}";
    HttpResponse<String> response = post("/scenes/execute", payload);
    assertEquals(200, response.statusCode());
    assertTrue(json(response).get("ok").booleanValue());
    assertEquals(4, json(response).get("executedCommands").intValue());
    assertEquals(json(get("/home")), json(response).get("snapshot"));
    assertFalse(device(json(response).get("snapshot"), "living-light").get("power").booleanValue());
    assertEquals(
        18,
        device(json(response).get("snapshot"), "living-thermostat")
            .get("targetTemperature")
            .doubleValue());
    assertEquals(
        20.0,
        device(json(response).get("snapshot"), "bedroom-thermostat")
            .get("targetTemperature")
            .doubleValue());
  }

  @Test
  void sceneInventoryErrorsAreIndexedAndHaveNoEffects() throws Exception {
    String[] invalid = {
      light(true).replace("living-light", "missing"),
      temperature("missing", 18),
      light(true).replace("living-light", "living-thermostat"),
      temperature("living-light", 18)
    };
    for (int kind = 0; kind < invalid.length; kind++) {
      for (int index = 0; index < 3; index++) {
        List<String> commands =
            new java.util.ArrayList<>(List.of(light(true), temperature("living-thermostat", 18)));
        commands.add(index, invalid[kind]);
        String before = get("/home").body();
        HttpResponse<String> response =
            post(
                "/scenes/execute",
                "{\"name\":\"invalid\",\"commands\":[" + String.join(",", commands) + "]}");
        assertError(
            response, kind < 2 ? 404 : 422, kind < 2 ? "UNKNOWN_DEVICE" : "INCOMPATIBLE_DEVICE");
        assertEquals(index, json(response).get("error").get("commandIndex").intValue());
        assertFalse(json(response).has("snapshot"));
        assertFalse(json(response).has("executedCommands"));
        assertEquals(before, get("/home").body());
      }
    }
  }

  @Test
  void acceptsOneAndFiftyCommandsButRejectsFiftyOne() throws Exception {
    for (int count : new int[] {1, 50, 51}) {
      String before = get("/home").body();
      String commands = String.join(",", java.util.Collections.nCopies(count, light(true)));
      HttpResponse<String> response =
          post("/scenes/execute", "{\"name\":\"boundary\",\"commands\":[" + commands + "]}");
      if (count <= 50) {
        assertEquals(200, response.statusCode());
        assertEquals(count, json(response).get("executedCommands").intValue());
      } else {
        assertError(response, 400, "INVALID_SCENE");
        assertEquals(before, get("/home").body());
      }
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"100", "22.00000000000000001"})
  void validatesEverySceneInputBeforeCallingEngine(String temperature) throws Exception {
    String before = get("/home").body();
    String scene =
        fixture("scenes/invalid-middle.json")
            .replace("living-light", "missing")
            .replace("\"temperature\": 100", "\"temperature\": " + temperature);
    HttpResponse<String> response = post("/scenes/execute", scene);
    assertError(response, 422, "INVALID_TEMPERATURE");
    assertEquals(1, json(response).get("error").get("commandIndex").intValue());
    assertEquals(before, get("/home").body());
  }

  @Test
  void executesNestedScenesAndCountsEveryExpandedCommand() throws Exception {
    String payload =
        """
        {"name":"evening","commands":[
          {"type":"scene-ref","sceneId":"warm"},
          {"type":"set-target-temperature","deviceId":"bedroom-thermostat","temperature":18},
          {"type":"scene-ref","sceneId":"warm"}],
         "scenes":{
          "warm":{"commands":[{"type":"scene-ref","sceneId":"bedroom"}]},
          "bedroom":{"commands":[
            {"type":"set-target-temperature","deviceId":"bedroom-thermostat","temperature":22.1}]}}}
        """;
    HttpResponse<String> response = post("/scenes/execute", payload);

    assertEquals(200, response.statusCode(), response.body());
    assertTrue(json(response).get("ok").booleanValue());
    assertEquals(3, json(response).get("executedCommands").intValue());
    assertEquals(json(get("/home")), json(response).get("snapshot"));
    assertEquals(
        22.1,
        device(json(response).get("snapshot"), "bedroom-thermostat")
            .get("targetTemperature")
            .doubleValue());
  }

  static Stream<Arguments> invalidNestedScenes() {
    String light = "{\"type\":\"set-light-power\",\"deviceId\":\"living-light\",\"power\":true}";
    return Stream.of(
        Arguments.of(
            "{\"name\":\"m\",\"commands\":["
                + light
                + ",{\"type\":\"scene-ref\",\"sceneId\":\"unknown\"}],\"scenes\":{}}",
            400,
            "UNKNOWN_SCENE",
            List.of(1)),
        Arguments.of(
            """
            {"name":"c","commands":[%s,{"type":"scene-ref","sceneId":"loop"}],
             "scenes":{"loop":{"commands":[{"type":"scene-ref","sceneId":"loop"}]}}}
            """
                .formatted(light),
            400,
            "SCENE_CYCLE",
            List.of(1, 0)),
        Arguments.of(
            """
            {"name":"c","commands":[{"type":"scene-ref","sceneId":"first"}],
             "scenes":{"first":{"commands":[{"type":"scene-ref","sceneId":"second"}]},
                       "second":{"commands":[{"type":"scene-ref","sceneId":"first"}]}}}
            """,
            400,
            "SCENE_CYCLE",
            List.of(0, 0, 0)),
        Arguments.of(
            """
            {"name":"d","commands":[{"type":"scene-ref","sceneId":"a"}],
             "scenes":{"a":{"commands":[{"type":"scene-ref","sceneId":"b"}]},
                       "b":{"commands":[{"type":"scene-ref","sceneId":"c"}]},
                       "c":{"commands":[{"type":"scene-ref","sceneId":"d"}]},
                       "d":{"commands":[{"type":"scene-ref","sceneId":"e"}]},
                       "e":{"commands":[%s]}}}
            """
                .formatted(light),
            400,
            "SCENE_LIMIT_EXCEEDED",
            List.of(0, 0, 0, 0, 0)),
        Arguments.of(
            """
            {"name":"t","commands":[{"type":"scene-ref","sceneId":"a"},
               {"type":"scene-ref","sceneId":"a"},{"type":"scene-ref","sceneId":"a"}],
             "scenes":{
               "a":{"commands":[{"type":"scene-ref","sceneId":"b"},
                 {"type":"scene-ref","sceneId":"b"},{"type":"scene-ref","sceneId":"b"}]},
               "b":{"commands":[{"type":"scene-ref","sceneId":"c"},
                 {"type":"scene-ref","sceneId":"c"},{"type":"scene-ref","sceneId":"c"}]},
               "c":{"commands":[%s,%s]}}}
            """
                .formatted(light, light),
            400,
            "SCENE_LIMIT_EXCEEDED",
            List.of(2, 2, 1, 0)),
        Arguments.of(
            """
            {"name":"i","commands":[%s,{"type":"scene-ref","sceneId":"warm"}],
             "scenes":{"warm":{"commands":[{"type":"scene-ref","sceneId":"bedroom"}]},
               "bedroom":{"commands":[{"type":"set-target-temperature",
                 "deviceId":"bedroom-thermostat","temperature":22.25}]}}}
            """
                .formatted(light),
            422,
            "INVALID_TEMPERATURE",
            List.of(1, 0, 0)),
        Arguments.of(
            """
            {"name":"u","commands":[{"type":"scene-ref","sceneId":"warm"}],
             "scenes":{"warm":{"commands":[%s,
               {"type":"set-light-power","deviceId":"missing","power":true}]}}}
            """
                .formatted(light),
            404,
            "UNKNOWN_DEVICE",
            List.of(0, 1)),
        Arguments.of(
            """
            {"name":"p","commands":[{"type":"scene-ref","sceneId":"missing"},
               {"type":"set-target-temperature","deviceId":"living-thermostat","temperature":99}],
             "scenes":{}}
            """,
            400,
            "UNKNOWN_SCENE",
            List.of(0)),
        Arguments.of(
            """
            {"name":"r","commands":[%s,{"type":"scene-ref","sceneId":"Bad id"}],"scenes":{}}
            """
                .formatted(light),
            400,
            "INVALID_REQUEST",
            List.of(1)),
        Arguments.of(
            """
            {"name":"r","commands":[{"type":"scene-ref","sceneId":"warm","extra":1}],
             "scenes":{"warm":{"commands":[%s]}}}
            """
                .formatted(light),
            400,
            "INVALID_REQUEST",
            List.of(0)),
        Arguments.of(
            """
            {"name":"r","commands":[{"type":"scene-ref","sceneId":"warm"}],
             "scenes":{"warm":{"commands":[null]}}}
            """,
            400,
            "INVALID_REQUEST",
            List.of(0, 0)),
        Arguments.of(
            """
            {"name":"r","commands":[{"type":"scene-ref","sceneId":"warm"}],
             "scenes":{"warm":{"commands":[{"type":"open-door","deviceId":"living-light"}]}}}
            """,
            400,
            "INVALID_COMMAND",
            List.of(0, 0)));
  }

  @ParameterizedTest
  @MethodSource("invalidNestedScenes")
  void rejectsNestedScenesWithTheirCommandPathAndNoEffects(
      String payload, int status, String code, List<Integer> commandPath) throws Exception {
    String before = get("/home").body();
    HttpResponse<String> response = post("/scenes/execute", payload);

    assertError(response, status, code);
    JsonNode error = json(response).get("error");
    assertEquals(mapper.valueToTree(commandPath), error.get("commandPath"));
    assertFalse(error.has("commandIndex"));
    assertFalse(json(response).has("snapshot"));
    assertFalse(json(response).has("executedCommands"));
    assertEquals(before, get("/home").body());
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "{'name':'s','commands':[%s],'scenes':null} | 400 | INVALID_REQUEST",
        "{'name':'s','commands':[%s],'scenes':[]} | 400 | INVALID_REQUEST",
        "{'name':'s','commands':[%s],'scenes':{},'extra':1} | 400 | INVALID_REQUEST",
        "{'name':'s','commands':[%s],'scenes':{'Bad':{'commands':[%s]}}} | 400 | INVALID_REQUEST",
        "{'name':'s','commands':[%s],'scenes':{'warm':{'commands':[%s],'x':1}}} | 400 | INVALID_REQUEST",
        "{'name':'s','commands':[%s],'scenes':{'warm':[%s]}} | 400 | INVALID_REQUEST",
        "{'name':' ','commands':[%s],'scenes':{}} | 400 | INVALID_SCENE",
        "{'name':'s','commands':[],'scenes':{}} | 400 | INVALID_SCENE",
        "{'name':'s','commands':[%s],'scenes':{'warm':{'commands':[]}}} | 400 | INVALID_SCENE",
        "{'name':'s','commands':[%s],'scenes':{'warm':{'commands':{}}}} | 400 | INVALID_SCENE",
        "{'name':'s','commands':[%s],'scenes':{'unused':{'commands':[%s]}}} | 400 | INVALID_SCENE"
      })
  void rejectsInvalidNestedStructureWithoutALocation(String template, int status, String code)
      throws Exception {
    String light = light(true);
    String before = get("/home").body();
    HttpResponse<String> response =
        post("/scenes/execute", template.replace('\'', '"').replace("%s", light));

    assertError(response, status, code);
    assertFalse(json(response).get("error").has("commandPath"));
    assertFalse(json(response).get("error").has("commandIndex"));
    assertEquals(before, get("/home").body());
  }

  @Test
  void rejectsFiftyOneDefinitionsAndKeepsReferencesOutOfFlatScenes() throws Exception {
    StringBuilder scenes = new StringBuilder();
    StringBuilder refs = new StringBuilder();
    for (int index = 0; index < 51; index++) {
      scenes.append(index == 0 ? "" : ",").append("\"s").append(index).append("\":{\"commands\":[");
      scenes.append(light(true)).append("]}");
      if (index < 50) {
        refs.append(index == 0 ? "" : ",").append("{\"type\":\"scene-ref\",\"sceneId\":\"s");
        refs.append(index).append("\"}");
      }
    }
    HttpResponse<String> response =
        post(
            "/scenes/execute",
            "{\"name\":\"many\",\"commands\":[" + refs + "],\"scenes\":{" + scenes + "}}");
    assertError(response, 400, "INVALID_SCENE");
    assertFalse(json(response).get("error").has("commandPath"));

    response =
        post(
            "/scenes/execute",
            "{\"name\":\"flat\",\"commands\":[{\"type\":\"scene-ref\",\"sceneId\":\"warm\"}]}");
    assertError(response, 400, "INVALID_COMMAND");
    assertEquals(0, json(response).get("error").get("commandIndex").intValue());
    assertFalse(json(response).get("error").has("commandPath"));
  }

  @Test
  void serializesConcurrentCommandsWithTheirOwnResultSnapshot() {
    List<CompletableFuture<Void>> futures =
        IntStream.range(0, 24)
            .mapToObj(
                index -> {
                  boolean power = index % 2 == 0;
                  return client
                      .sendAsync(
                          request("/commands", light(power)), HttpResponse.BodyHandlers.ofString())
                      .thenAccept(
                          response -> {
                            try {
                              assertEquals(200, response.statusCode());
                              assertEquals(
                                  power,
                                  device(json(response).get("snapshot"), "living-light")
                                      .get("power")
                                      .booleanValue());
                            } catch (Exception exception) {
                              throw new IllegalStateException(exception);
                            }
                          });
                })
            .toList();
    CompletableFuture.allOf(futures.toArray(CompletableFuture<?>[]::new)).join();
  }

  @Test
  void allowsReactDevelopmentOriginOnlyWhenConfigured() throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder(uri("/commands"))
            .header("Origin", "http://localhost:5173")
            .header("Access-Control-Request-Method", "POST")
            .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
            .build();
    HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
    assertEquals(
        "http://localhost:5173",
        response.headers().firstValue("Access-Control-Allow-Origin").orElseThrow());
  }

  private static JsonNode device(JsonNode snapshot, String id) {
    for (JsonNode device : snapshot.get("devices")) {
      if (id.equals(device.get("id").textValue())) {
        return device;
      }
    }
    throw new AssertionError("Device not found in snapshot: " + id);
  }

  private static String fixture(String file) throws IOException {
    return new ClassPathResource("fixtures/" + file).getContentAsString(StandardCharsets.UTF_8);
  }

  private static String temperature(String id, double value) {
    return "{\"type\":\"set-target-temperature\",\"deviceId\":\""
        + id
        + "\",\"temperature\":"
        + value
        + "}";
  }

  private static String motion(String sensorId, boolean motion) {
    return "{\"sensorId\":\"" + sensorId + "\",\"motion\":" + motion + "}";
  }

  private static String light(boolean power) {
    return "{\"type\":\"set-light-power\",\"deviceId\":\"living-light\",\"power\":" + power + "}";
  }

  private URI uri(String path) {
    return URI.create("http://127.0.0.1:" + port + "/api/v1" + path);
  }

  private HttpRequest request(String path, String body) {
    return HttpRequest.newBuilder(uri(path))
        .timeout(Duration.ofSeconds(10))
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(body))
        .build();
  }

  private HttpResponse<String> post(String path, String body) throws Exception {
    return client.send(request(path, body), HttpResponse.BodyHandlers.ofString());
  }

  private HttpResponse<String> get(String path) throws Exception {
    return client.send(
        HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(10)).GET().build(),
        HttpResponse.BodyHandlers.ofString());
  }

  private JsonNode json(HttpResponse<String> response) throws Exception {
    return mapper.readTree(response.body());
  }

  private void assertError(HttpResponse<String> response, int status, String code)
      throws Exception {
    assertEquals(status, response.statusCode(), response.body());
    JsonNode body = json(response);
    assertFalse(body.get("ok").booleanValue());
    assertEquals(code, body.get("error").get("code").textValue());
  }
}

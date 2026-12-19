package ro.upb.sasps.smarthome.server;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ro.upb.sasps.smarthome.contracts.HomeSnapshot;

@RestController
@RequestMapping("/api/v1")
public final class HomeController {
  private final HomeSession session;
  private final RequestMapper mapper;

  public HomeController(HomeSession session, RequestMapper mapper) {
    this.session = session;
    this.mapper = mapper;
  }

  @GetMapping("/health")
  public Map<String, String> health() {
    return Map.of("status", "UP");
  }

  @GetMapping("/home")
  public HomeSnapshot home() {
    return session.snapshot();
  }

  @PostMapping(value = "/commands", consumes = "application/json")
  public ExecutionResponse execute(@RequestBody JsonNode body) {
    return session.execute(mapper.command(body));
  }

  @PostMapping(value = "/sensors/motion", consumes = "application/json")
  public ExecutionResponse reportMotion(@RequestBody JsonNode body) {
    return session.reportMotion(mapper.motionReading(body));
  }

  @PostMapping(value = "/automation/temperature-mode", consumes = "application/json")
  public TemperatureModeResponse selectTemperatureMode(@RequestBody JsonNode body) {
    return session.selectTemperatureMode(mapper.temperatureMode(body));
  }

  @PostMapping(value = "/sensors/temperature", consumes = "application/json")
  public ExecutionResponse reportTemperature(@RequestBody JsonNode body) {
    return session.reportTemperature(mapper.temperatureReading(body));
  }

  @PostMapping(value = "/sensors/window", consumes = "application/json")
  public ExecutionResponse reportWindow(@RequestBody JsonNode body) {
    return session.reportWindow(mapper.windowReading(body));
  }

  @PostMapping(value = "/automation/quiet-mode", consumes = "application/json")
  public QuietModeResponse selectQuietMode(@RequestBody JsonNode body) {
    return session.selectQuietMode(mapper.quietMode(body));
  }

  @PostMapping(value = "/scenes/execute", consumes = "application/json")
  public ExecutionResponse executeScene(@RequestBody JsonNode body) {
    if (mapper.isNestedScene(body)) {
      return session.executeNestedScene(mapper.nestedScene(body));
    }
    return session.executeScene(mapper.scene(body));
  }
}

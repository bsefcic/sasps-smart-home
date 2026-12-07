package ro.upb.sasps.smarthome.server;

import java.util.Locale;
import org.springframework.stereotype.Service;
import ro.upb.sasps.smarthome.contracts.CommandResult;
import ro.upb.sasps.smarthome.contracts.HomeCommand;
import ro.upb.sasps.smarthome.contracts.HomeSnapshot;
import ro.upb.sasps.smarthome.contracts.NestedSceneRequest;
import ro.upb.sasps.smarthome.contracts.SceneRequest;
import ro.upb.sasps.smarthome.contracts.SceneResult;
import ro.upb.sasps.smarthome.contracts.SmartHome;
import ro.upb.sasps.smarthome.contracts.TemperatureMode;
import ro.upb.sasps.smarthome.contracts.TemperatureReading;
import ro.upb.sasps.smarthome.contracts.TemperatureResult;

/** Neutral synchronization: one home per process, same policy for both variants. */
@Service
public final class HomeSession {
  private final SmartHome home;

  public HomeSession(SmartHome home) {
    this.home = home;
  }

  public synchronized HomeSnapshot snapshot() {
    return home.getSnapshot();
  }

  public synchronized ExecutionResponse execute(HomeCommand command) {
    requireSuccess(home.execute(command));
    return new ExecutionResponse(true, 1, home.getSnapshot());
  }

  public synchronized ExecutionResponse executeScene(SceneRequest scene) {
    requireSuccess(home.executeScene(scene));
    return new ExecutionResponse(true, scene.commands().size(), home.getSnapshot());
  }

  public synchronized ExecutionResponse executeNestedScene(NestedSceneRequest scene) {
    SceneResult result = home.executeNestedScene(scene);
    requireSuccess(result.result());
    return new ExecutionResponse(true, result.executedCommands(), home.getSnapshot());
  }

  public synchronized ExecutionResponse reportMotion(MotionReading reading) {
    requireSuccess(home.reportMotion(reading.sensorId(), reading.motion()));
    return new ExecutionResponse(true, 1, home.getSnapshot());
  }

  public synchronized TemperatureModeResponse selectTemperatureMode(TemperatureMode mode) {
    home.selectTemperatureMode(mode);
    return new TemperatureModeResponse(true, mode.name().toLowerCase(Locale.ROOT));
  }

  public synchronized ExecutionResponse reportTemperature(TemperatureReading reading) {
    TemperatureResult result = home.reportTemperature(reading);
    requireSuccess(result.result());
    return new ExecutionResponse(true, result.executedCommands(), home.getSnapshot());
  }

  private static void requireSuccess(CommandResult result) {
    if (!result.ok()) {
      throw new ApiException(
          result.code(), result.message(), result.commandIndex(), result.commandPath());
    }
  }
}

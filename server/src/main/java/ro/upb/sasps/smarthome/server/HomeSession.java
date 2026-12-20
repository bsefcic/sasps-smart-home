package ro.upb.sasps.smarthome.server;

import java.util.Locale;
import org.springframework.stereotype.Service;
import ro.upb.sasps.smarthome.contracts.CommandResult;
import ro.upb.sasps.smarthome.contracts.HomeCommand;
import ro.upb.sasps.smarthome.contracts.HomeSnapshot;
import ro.upb.sasps.smarthome.contracts.HouseholdMember;
import ro.upb.sasps.smarthome.contracts.HouseholdResult;
import ro.upb.sasps.smarthome.contracts.NestedSceneRequest;
import ro.upb.sasps.smarthome.contracts.SceneRequest;
import ro.upb.sasps.smarthome.contracts.SceneResult;
import ro.upb.sasps.smarthome.contracts.SmartHome;
import ro.upb.sasps.smarthome.contracts.TemperatureMode;
import ro.upb.sasps.smarthome.contracts.TemperatureReading;
import ro.upb.sasps.smarthome.contracts.TemperatureResult;
import ro.upb.sasps.smarthome.contracts.WindowReading;
import ro.upb.sasps.smarthome.contracts.WindowResult;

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

  public synchronized ExecutionResponse reportWindow(WindowReading reading) {
    WindowResult result = home.reportWindow(reading);
    requireSuccess(result.result());
    return new ExecutionResponse(true, result.executedCommands(), home.getSnapshot());
  }

  public synchronized QuietModeResponse selectQuietMode(boolean enabled) {
    home.selectQuietMode(enabled);
    return new QuietModeResponse(true, enabled);
  }

  public synchronized MemberView.ListResponse members(String requester) {
    return list(home.members(requester));
  }

  public synchronized MemberView.SingleResponse member(String requester, String name) {
    HouseholdResult result = home.member(requester, name);
    requireSuccess(result.result());
    return new MemberView.SingleResponse(true, MemberView.of(result.members().get(0)));
  }

  public synchronized MemberView.ListResponse addMember(String requester, HouseholdMember member) {
    return list(home.addMember(requester, member));
  }

  public synchronized MemberView.ListResponse changeMemberRole(
      String requester, HouseholdMember member) {
    return list(home.changeMemberRole(requester, member));
  }

  public synchronized MemberView.ListResponse removeMember(String requester, String name) {
    return list(home.removeMember(requester, name));
  }

  public synchronized MemberView.ListResponse transferOwnership(String requester, String newOwner) {
    return list(home.transferOwnership(requester, newOwner));
  }

  private static MemberView.ListResponse list(HouseholdResult result) {
    requireSuccess(result.result());
    return new MemberView.ListResponse(true, MemberView.of(result.members()));
  }

  private static void requireSuccess(CommandResult result) {
    if (!result.ok()) {
      throw new ApiException(
          result.code(), result.message(), result.commandIndex(), result.commandPath());
    }
  }
}

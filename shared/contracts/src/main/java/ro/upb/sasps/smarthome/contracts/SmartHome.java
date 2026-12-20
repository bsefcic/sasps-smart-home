package ro.upb.sasps.smarthome.contracts;

public interface SmartHome {
  CommandResult execute(HomeCommand command);

  HomeSnapshot getSnapshot();

  CommandResult reportMotion(String sensorId, boolean motion);

  void selectTemperatureMode(TemperatureMode mode);

  TemperatureResult reportTemperature(TemperatureReading reading);

  WindowResult reportWindow(WindowReading reading);

  void selectQuietMode(boolean enabled);

  /**
   * Executes a flat scene after validating every command, without partial effects on invalid input.
   */
  default CommandResult executeScene(SceneRequest scene) {
    return CommandResult.failure(
        ErrorCode.NOT_IMPLEMENTED, "Scene execution is not implemented yet.");
  }

  SceneResult executeNestedScene(NestedSceneRequest scene);

  HouseholdResult members(String requester);

  HouseholdResult member(String requester, String name);

  HouseholdResult addMember(String requester, HouseholdMember member);

  HouseholdResult changeMemberRole(String requester, HouseholdMember member);

  HouseholdResult removeMember(String requester, String name);

  HouseholdResult transferOwnership(String requester, String newOwner);
}

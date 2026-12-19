package ro.upb.sasps.smarthome.baseline;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import ro.upb.sasps.smarthome.contracts.CommandResult;
import ro.upb.sasps.smarthome.contracts.ContractChecks;
import ro.upb.sasps.smarthome.contracts.DeviceSnapshot;
import ro.upb.sasps.smarthome.contracts.HomeCommand;
import ro.upb.sasps.smarthome.contracts.HomeSnapshot;
import ro.upb.sasps.smarthome.contracts.HouseholdMember;
import ro.upb.sasps.smarthome.contracts.HouseholdResult;
import ro.upb.sasps.smarthome.contracts.InvalidSceneEntry;
import ro.upb.sasps.smarthome.contracts.LightSnapshot;
import ro.upb.sasps.smarthome.contracts.MemberRole;
import ro.upb.sasps.smarthome.contracts.NestedSceneRequest;
import ro.upb.sasps.smarthome.contracts.SceneEntry;
import ro.upb.sasps.smarthome.contracts.SceneReference;
import ro.upb.sasps.smarthome.contracts.SceneRequest;
import ro.upb.sasps.smarthome.contracts.SceneResult;
import ro.upb.sasps.smarthome.contracts.SetLightPower;
import ro.upb.sasps.smarthome.contracts.SetTargetTemperature;
import ro.upb.sasps.smarthome.contracts.SmartHome;
import ro.upb.sasps.smarthome.contracts.TemperatureMode;
import ro.upb.sasps.smarthome.contracts.TemperatureReading;
import ro.upb.sasps.smarthome.contracts.TemperatureResult;
import ro.upb.sasps.smarthome.contracts.ThermostatSnapshot;
import ro.upb.sasps.smarthome.contracts.WindowReading;
import ro.upb.sasps.smarthome.contracts.WindowResult;
import ro.upb.sasps.smarthome.simulators.VendorALight;
import ro.upb.sasps.smarthome.simulators.VendorAThermostat;
import ro.upb.sasps.smarthome.simulators.VendorBThermostat;

/** Direct centralized control; correctness is not intentionally weakened. */
public final class BaselineHome implements SmartHome {
  private static final String LIVING_LIGHT_ID = "living-light";
  private static final String LIVING_THERMOSTAT_ID = "living-thermostat";
  private static final String BEDROOM_THERMOSTAT_ID = "bedroom-thermostat";
  private static final String LIVING_MOTION_SENSOR_ID = "living-motion";
  private static final String LIVING_TEMPERATURE_SENSOR_ID = "living-temperature";
  private static final String LIVING_WINDOW_SENSOR_ID = "living-window";
  private static final double WINDOW_SAFETY_TEMPERATURE = 10.0;

  private final Map<String, VendorALight> lights = new LinkedHashMap<>();

  private final Map<String, VendorAThermostat> vendorAThermostats = new LinkedHashMap<>();

  private final Map<String, VendorBThermostat> vendorBThermostats = new LinkedHashMap<>();

  private final Map<String, String> motionSensorLights = new LinkedHashMap<>();

  private final Map<String, Boolean> motionReadings = new LinkedHashMap<>();

  private final Household household = new Household();

  private TemperatureMode temperatureMode = TemperatureMode.COMFORT;
  private boolean livingWindowOpen;
  private boolean quietMode;

  public BaselineHome() {
    lights.put(LIVING_LIGHT_ID, new VendorALight(LIVING_LIGHT_ID));
    vendorAThermostats.put(LIVING_THERMOSTAT_ID, new VendorAThermostat(LIVING_THERMOSTAT_ID));
    vendorBThermostats.put(BEDROOM_THERMOSTAT_ID, new VendorBThermostat(BEDROOM_THERMOSTAT_ID));
    motionSensorLights.put(LIVING_MOTION_SENSOR_ID, LIVING_LIGHT_ID);
    motionReadings.put(LIVING_MOTION_SENSOR_ID, false);
  }

  @Override
  public CommandResult reportMotion(String sensorId, boolean motion) {
    if (!motionSensorLights.containsKey(sensorId)) {
      return CommandResult.unknownDevice(sensorId);
    }
    boolean started = motion && !motionReadings.get(sensorId);
    motionReadings.put(sensorId, motion);
    if (started && !quietMode) {
      lights.get(motionSensorLights.get(sensorId)).setPower(VendorALight.Power.ENABLED);
    }
    return CommandResult.success();
  }

  @Override
  public void selectTemperatureMode(TemperatureMode mode) {
    temperatureMode = Objects.requireNonNull(mode, "mode");
  }

  @Override
  public TemperatureResult reportTemperature(TemperatureReading reading) {
    if (!LIVING_TEMPERATURE_SENSOR_ID.equals(reading.sensorId())) {
      return TemperatureResult.failure(CommandResult.unknownDevice(reading.sensorId()));
    }
    return switch (temperatureMode) {
      case COMFORT -> regulateTemperature(reading.temperature(), 21.0, 22.0);
      case ECO -> regulateTemperature(reading.temperature(), 17.0, 18.0);
    };
  }

  private TemperatureResult regulateTemperature(
      double temperature, double threshold, double target) {
    if (livingWindowOpen || temperature >= threshold) {
      return TemperatureResult.success(0);
    }
    apply(new SetTargetTemperature(LIVING_THERMOSTAT_ID, target));
    return TemperatureResult.success(1);
  }

  @Override
  public WindowResult reportWindow(WindowReading reading) {
    Objects.requireNonNull(reading, "reading");
    if (!LIVING_WINDOW_SENSOR_ID.equals(reading.sensorId())) {
      return WindowResult.failure(CommandResult.unknownDevice(reading.sensorId()));
    }
    boolean opened = reading.open() && !livingWindowOpen;
    livingWindowOpen = reading.open();
    if (opened) {
      apply(new SetTargetTemperature(LIVING_THERMOSTAT_ID, WINDOW_SAFETY_TEMPERATURE));
      return WindowResult.success(1);
    }
    return WindowResult.success(0);
  }

  @Override
  public void selectQuietMode(boolean enabled) {
    quietMode = enabled;
  }

  @Override
  public CommandResult execute(HomeCommand command) {
    Objects.requireNonNull(command, "command");
    CommandResult result = validate(command);
    if (result.ok()) {
      apply(command);
    }
    return result;
  }

  @Override
  public CommandResult executeScene(SceneRequest scene) {
    Objects.requireNonNull(scene, "scene");
    for (int index = 0; index < scene.commands().size(); index++) {
      CommandResult result = validate(scene.commands().get(index));
      if (!result.ok()) {
        return result.atCommand(index);
      }
    }
    for (HomeCommand command : scene.commands()) {
      apply(command);
    }
    return CommandResult.success();
  }

  @Override
  public SceneResult executeNestedScene(NestedSceneRequest scene) {
    Objects.requireNonNull(scene, "scene");
    Expansion expansion = new Expansion(new ArrayList<>(), new ArrayList<>(), new HashSet<>());
    CommandResult result =
        expand(scene.scenes(), scene.commands(), List.of(), new HashSet<>(), expansion);
    if (!result.ok()) {
      return SceneResult.failure(result);
    }
    for (String id : scene.scenes().keySet()) {
      if (!expansion.reached().contains(id)) {
        return SceneResult.failure(CommandResult.unreachableScene(id));
      }
    }
    for (int index = 0; index < expansion.commands().size(); index++) {
      result = validate(expansion.commands().get(index));
      if (!result.ok()) {
        return SceneResult.failure(result.atPath(expansion.paths().get(index)));
      }
    }
    for (HomeCommand command : expansion.commands()) {
      apply(command);
    }
    return SceneResult.success(expansion.commands().size());
  }

  private record Expansion(
      List<HomeCommand> commands, List<List<Integer>> paths, Set<String> reached) {}

  private CommandResult expand(
      Map<String, List<SceneEntry>> scenes,
      List<SceneEntry> entries,
      List<Integer> path,
      Set<String> active,
      Expansion expansion) {
    for (int index = 0; index < entries.size(); index++) {
      List<Integer> entryPath = new ArrayList<>(path);
      entryPath.add(index);
      SceneEntry entry = entries.get(index);
      if (entry instanceof InvalidSceneEntry invalid) {
        return invalid.toResult().atPath(entryPath);
      }
      if (entry instanceof HomeCommand command) {
        if (expansion.commands().size() == ContractChecks.MAX_SCENE_COMMANDS) {
          return CommandResult.sceneSizeExceeded().atPath(entryPath);
        }
        expansion.commands().add(command);
        expansion.paths().add(entryPath);
        continue;
      }
      String id = ((SceneReference) entry).sceneId();
      if (!scenes.containsKey(id)) {
        return CommandResult.unknownScene(id).atPath(entryPath);
      }
      if (active.contains(id)) {
        return CommandResult.sceneCycle(id).atPath(entryPath);
      }
      if (entryPath.size() == ContractChecks.MAX_SCENE_DEPTH) {
        return CommandResult.sceneDepthExceeded().atPath(entryPath);
      }
      expansion.reached().add(id);
      active.add(id);
      CommandResult result = expand(scenes, scenes.get(id), entryPath, active, expansion);
      active.remove(id);
      if (!result.ok()) {
        return result;
      }
    }
    return CommandResult.success();
  }

  @Override
  public HouseholdResult members(String requester) {
    String name = ContractChecks.normalizeMemberName(requester);
    return household(name, () -> list(household.members(name)));
  }

  @Override
  public HouseholdResult member(String requester, String name) {
    String requesterName = ContractChecks.normalizeMemberName(requester);
    String key = ContractChecks.normalizeMemberName(name);
    return household(
        requesterName,
        () -> {
          Optional<MemberRole> role = household.roleOf(requesterName, key);
          if (role.isEmpty()) {
            return HouseholdResult.failure(CommandResult.unknownMember(key));
          }
          return HouseholdResult.success(List.of(new HouseholdMember(key, role.get())));
        });
  }

  @Override
  public HouseholdResult addMember(String requester, HouseholdMember member) {
    String name = ContractChecks.normalizeMemberName(requester);
    Objects.requireNonNull(member, "member");
    return household(
        name,
        () -> {
          household.add(name, member.name(), member.role());
          return list(household.members(name));
        });
  }

  @Override
  public HouseholdResult changeMemberRole(String requester, HouseholdMember member) {
    String name = ContractChecks.normalizeMemberName(requester);
    Objects.requireNonNull(member, "member");
    return household(
        name,
        () -> {
          household.changeRole(name, member.name(), member.role());
          return list(household.members(name));
        });
  }

  @Override
  public HouseholdResult removeMember(String requester, String target) {
    String name = ContractChecks.normalizeMemberName(requester);
    String key = ContractChecks.normalizeMemberName(target);
    return household(
        name,
        () -> {
          if (!household.remove(name, key)) {
            return HouseholdResult.failure(CommandResult.unknownMember(key));
          }
          return list(household.members(name));
        });
  }

  @Override
  public HouseholdResult transferOwnership(String requester, String newOwner) {
    String name = ContractChecks.normalizeMemberName(requester);
    String key = ContractChecks.normalizeMemberName(newOwner);
    return household(
        name,
        () -> {
          household.transferOwnership(name, key);
          return list(household.members(name));
        });
  }

  private static HouseholdResult household(String requester, Supplier<HouseholdResult> operation) {
    try {
      return operation.get();
    } catch (AccessDeniedException exception) {
      return HouseholdResult.failure(CommandResult.accessDenied(requester));
    } catch (HouseholdRuleException exception) {
      return HouseholdResult.failure(exception.result());
    }
  }

  private static HouseholdResult list(Map<String, MemberRole> members) {
    List<HouseholdMember> result = new ArrayList<>();
    members.forEach((name, role) -> result.add(new HouseholdMember(name, role)));
    return HouseholdResult.success(result);
  }

  private void apply(HomeCommand command) {
    if (command instanceof SetLightPower request) {
      lights
          .get(request.deviceId())
          .setPower(request.power() ? VendorALight.Power.ENABLED : VendorALight.Power.DISABLED);
    } else {
      SetTargetTemperature request = (SetTargetTemperature) command;
      VendorAThermostat vendorA = vendorAThermostats.get(request.deviceId());
      if (vendorA != null) {
        vendorA.setTargetDeciCelsius((int) Math.round(request.temperature() * 10));
      } else {
        vendorBThermostats
            .get(request.deviceId())
            .applyTargetFahrenheit(request.temperature() * 9.0 / 5.0 + 32.0);
      }
    }
  }

  private CommandResult validate(HomeCommand command) {
    if (command instanceof SetLightPower request) {
      if (lights.containsKey(request.deviceId())) {
        return CommandResult.success();
      }
      return hasThermostat(request.deviceId())
          ? CommandResult.incompatibleDevice(request.deviceId(), "set-light-power")
          : CommandResult.unknownDevice(request.deviceId());
    }
    SetTargetTemperature request = (SetTargetTemperature) command;
    if (hasThermostat(request.deviceId())) {
      return CommandResult.success();
    }
    return lights.containsKey(request.deviceId())
        ? CommandResult.incompatibleDevice(request.deviceId(), "set-target-temperature")
        : CommandResult.unknownDevice(request.deviceId());
  }

  private boolean hasThermostat(String deviceId) {
    return vendorAThermostats.containsKey(deviceId) || vendorBThermostats.containsKey(deviceId);
  }

  @Override
  public HomeSnapshot getSnapshot() {
    ArrayList<DeviceSnapshot> devices = new ArrayList<>();
    lights
        .values()
        .forEach(
            light ->
                devices.add(
                    new LightSnapshot(
                        light.id(), light.readPower() == VendorALight.Power.ENABLED)));
    vendorAThermostats
        .values()
        .forEach(
            thermostat ->
                devices.add(
                    new ThermostatSnapshot(
                        thermostat.id(), thermostat.readTargetDeciCelsius() / 10.0)));
    vendorBThermostats
        .values()
        .forEach(
            thermostat -> {
              double celsius = (thermostat.getTargetFahrenheit() - 32.0) * 5.0 / 9.0;
              devices.add(
                  new ThermostatSnapshot(thermostat.serialId(), Math.round(celsius * 10.0) / 10.0));
            });
    devices.sort(Comparator.comparing(DeviceSnapshot::id));
    return new HomeSnapshot(devices);
  }
}

package ro.upb.sasps.smarthome.patterns;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import ro.upb.sasps.smarthome.contracts.CommandResult;
import ro.upb.sasps.smarthome.contracts.ContractChecks;
import ro.upb.sasps.smarthome.contracts.DeviceSnapshot;
import ro.upb.sasps.smarthome.contracts.HomeCommand;
import ro.upb.sasps.smarthome.contracts.HomeSnapshot;
import ro.upb.sasps.smarthome.contracts.HouseholdMember;
import ro.upb.sasps.smarthome.contracts.HouseholdResult;
import ro.upb.sasps.smarthome.contracts.LightSnapshot;
import ro.upb.sasps.smarthome.contracts.MemberRole;
import ro.upb.sasps.smarthome.contracts.NestedSceneRequest;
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

public final class PatternsHome implements SmartHome {
  private static final String LIVING_LIGHT_ID = "living-light";
  private static final String LIVING_THERMOSTAT_ID = "living-thermostat";
  private static final String BEDROOM_THERMOSTAT_ID = "bedroom-thermostat";
  private static final String LIVING_MOTION_SENSOR_ID = "living-motion";
  private static final String LIVING_TEMPERATURE_SENSOR_ID = "living-temperature";
  private static final String LIVING_WINDOW_SENSOR_ID = "living-window";

  private final Map<String, Light> lights = new LinkedHashMap<>();

  private final Map<String, Thermostat> thermostats = new LinkedHashMap<>();

  private final Map<String, MotionSensor> motionSensors = new LinkedHashMap<>();

  private final Household household = new Household();

  private final AutomationMediator mediator = new AutomationMediator();
  private final TemperatureSensor temperatureSensor =
      new TemperatureSensor(LIVING_TEMPERATURE_SENSOR_ID);
  private final WindowSensor windowSensor = new WindowSensor(LIVING_WINDOW_SENSOR_ID);
  private final TemperatureAutomation temperatureAutomation;
  private final QuietModeRestriction quietModeRestriction;

  public PatternsHome() {
    Light light = new VendorALightAdapter(new VendorALight(LIVING_LIGHT_ID));
    lights.put(LIVING_LIGHT_ID, light);
    Thermostat livingThermostat =
        new VendorAThermostatAdapter(new VendorAThermostat(LIVING_THERMOSTAT_ID));
    thermostats.put(LIVING_THERMOSTAT_ID, livingThermostat);
    thermostats.put(
        BEDROOM_THERMOSTAT_ID,
        new VendorBThermostatAdapter(new VendorBThermostat(BEDROOM_THERMOSTAT_ID)));
    MotionSensor sensor = new MotionSensor(LIVING_MOTION_SENSOR_ID);
    sensor.subscribe(new MotionLightAutomation(light, mediator));
    motionSensors.put(LIVING_MOTION_SENSOR_ID, sensor);
    temperatureAutomation = new TemperatureAutomation(livingThermostat, mediator);
    temperatureSensor.subscribe(temperatureAutomation);
    windowSensor.subscribe(new WindowSafetyAutomation(livingThermostat, mediator));
    quietModeRestriction = new QuietModeRestriction(LIVING_LIGHT_ID, mediator);
  }

  @Override
  public CommandResult reportMotion(String sensorId, boolean motion) {
    MotionSensor sensor = motionSensors.get(sensorId);
    if (sensor == null) {
      return CommandResult.unknownDevice(sensorId);
    }
    sensor.report(motion);
    return CommandResult.success();
  }

  @Override
  public void selectTemperatureMode(TemperatureMode mode) {
    temperatureAutomation.selectMode(mode);
  }

  @Override
  public TemperatureResult reportTemperature(TemperatureReading reading) {
    if (!temperatureSensor.id().equals(reading.sensorId())) {
      return TemperatureResult.failure(CommandResult.unknownDevice(reading.sensorId()));
    }
    return TemperatureResult.success(temperatureSensor.report(reading.temperature()));
  }

  @Override
  public WindowResult reportWindow(WindowReading reading) {
    if (!windowSensor.id().equals(reading.sensorId())) {
      return WindowResult.failure(CommandResult.unknownDevice(reading.sensorId()));
    }
    return WindowResult.success(windowSensor.report(reading.open()));
  }

  @Override
  public void selectQuietMode(boolean enabled) {
    quietModeRestriction.setEnabled(enabled);
  }

  @Override
  public CommandResult execute(HomeCommand command) {
    Objects.requireNonNull(command, "command");
    CommandResult result = validate(command);
    if (result.ok()) {
      buildCommand(command).execute();
    }
    return result;
  }

  @Override
  public CommandResult executeScene(SceneRequest scene) {
    Objects.requireNonNull(scene, "scene");
    ArrayList<Command> commands = new ArrayList<>();
    for (int index = 0; index < scene.commands().size(); index++) {
      HomeCommand request = scene.commands().get(index);
      CommandResult result = validate(request);
      if (!result.ok()) {
        return result.atCommand(index);
      }
      commands.add(buildCommand(request));
    }
    new SceneCommand(commands).execute();
    return CommandResult.success();
  }

  @Override
  public SceneResult executeNestedScene(NestedSceneRequest scene) {
    Objects.requireNonNull(scene, "scene");
    SceneCompiler compiler = new SceneCompiler(scene.scenes(), this::validate, this::buildCommand);
    CommandResult result = compiler.compile(scene.commands());
    if (!result.ok()) {
      return SceneResult.failure(result);
    }
    compiler.scene().execute();
    return SceneResult.success(compiler.commandCount());
  }

  @Override
  public HouseholdResult members(String requester) {
    return asMember(requester, members -> list(members.members()));
  }

  @Override
  public HouseholdResult member(String requester, String name) {
    String key = ContractChecks.normalizeMemberName(name);
    return asMember(
        requester,
        members ->
            members
                .roleOf(key)
                .map(role -> HouseholdResult.success(List.of(new HouseholdMember(key, role))))
                .orElseGet(() -> HouseholdResult.failure(CommandResult.unknownMember(key))));
  }

  @Override
  public HouseholdResult addMember(String requester, HouseholdMember member) {
    Objects.requireNonNull(member, "member");
    return asMember(
        requester,
        members -> {
          members.add(member.name(), member.role());
          return list(household.members());
        });
  }

  @Override
  public HouseholdResult changeMemberRole(String requester, HouseholdMember member) {
    Objects.requireNonNull(member, "member");
    return asMember(
        requester,
        members -> {
          members.changeRole(member.name(), member.role());
          return list(household.members());
        });
  }

  @Override
  public HouseholdResult removeMember(String requester, String name) {
    String key = ContractChecks.normalizeMemberName(name);
    return asMember(
        requester,
        members ->
            members.remove(key)
                ? list(household.members())
                : HouseholdResult.failure(CommandResult.unknownMember(key)));
  }

  @Override
  public HouseholdResult transferOwnership(String requester, String newOwner) {
    String key = ContractChecks.normalizeMemberName(newOwner);
    return asMember(
        requester,
        members -> {
          members.transferOwnership(key);
          return list(household.members());
        });
  }

  /** Runs one request through the protection proxy of the requesting member. */
  private HouseholdResult asMember(
      String requester, Function<HouseholdMembers, HouseholdResult> operation) {
    String name = ContractChecks.normalizeMemberName(requester);
    try {
      return operation.apply(new HouseholdProxy(household, name));
    } catch (AccessDeniedException exception) {
      return HouseholdResult.failure(CommandResult.accessDenied(name));
    } catch (HouseholdRuleException exception) {
      return HouseholdResult.failure(exception.result());
    }
  }

  private static HouseholdResult list(Map<String, MemberRole> members) {
    ArrayList<HouseholdMember> result = new ArrayList<>();
    members.forEach((name, role) -> result.add(new HouseholdMember(name, role)));
    return HouseholdResult.success(result);
  }

  private Command buildCommand(HomeCommand command) {
    if (command instanceof SetLightPower request) {
      return new SetLightPowerCommand(lights.get(request.deviceId()), request.power());
    }
    SetTargetTemperature request = (SetTargetTemperature) command;
    return new SetTargetTemperatureCommand(
        thermostats.get(request.deviceId()), request.temperature());
  }

  private CommandResult validate(HomeCommand command) {
    if (command instanceof SetLightPower request) {
      if (lights.containsKey(request.deviceId())) {
        return CommandResult.success();
      }
      return thermostats.containsKey(request.deviceId())
          ? CommandResult.incompatibleDevice(request.deviceId(), "set-light-power")
          : CommandResult.unknownDevice(request.deviceId());
    }
    SetTargetTemperature request = (SetTargetTemperature) command;
    if (thermostats.containsKey(request.deviceId())) {
      return CommandResult.success();
    }
    return lights.containsKey(request.deviceId())
        ? CommandResult.incompatibleDevice(request.deviceId(), "set-target-temperature")
        : CommandResult.unknownDevice(request.deviceId());
  }

  @Override
  public HomeSnapshot getSnapshot() {
    ArrayList<DeviceSnapshot> devices = new ArrayList<>();
    lights.values().forEach(light -> devices.add(new LightSnapshot(light.id(), light.isOn())));
    thermostats
        .values()
        .forEach(
            thermostat ->
                devices.add(
                    new ThermostatSnapshot(thermostat.id(), thermostat.targetTemperature())));
    devices.sort(Comparator.comparing(DeviceSnapshot::id));
    return new HomeSnapshot(devices);
  }
}

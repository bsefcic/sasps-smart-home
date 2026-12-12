package ro.upb.sasps.smarthome.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import ro.upb.sasps.smarthome.contracts.CommandResult;
import ro.upb.sasps.smarthome.contracts.ErrorCode;
import ro.upb.sasps.smarthome.contracts.HomeSnapshot;
import ro.upb.sasps.smarthome.contracts.LightSnapshot;
import ro.upb.sasps.smarthome.contracts.NestedSceneRequest;
import ro.upb.sasps.smarthome.contracts.SceneReference;
import ro.upb.sasps.smarthome.contracts.SceneRequest;
import ro.upb.sasps.smarthome.contracts.SceneResult;
import ro.upb.sasps.smarthome.contracts.SetLightPower;
import ro.upb.sasps.smarthome.contracts.SmartHome;
import ro.upb.sasps.smarthome.contracts.ToggleLight;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class PilotToggleLightEngineTest {
  @Autowired SmartHome home;

  @Test
  void toggleLightContractValidatesDeviceId() {
    assertThrows(IllegalArgumentException.class, () -> new ToggleLight(null));
    assertThrows(IllegalArgumentException.class, () -> new ToggleLight(""));
    assertThrows(IllegalArgumentException.class, () -> new ToggleLight("Living-Light"));
    assertEquals("living-light", new ToggleLight("living-light").deviceId());
  }

  @Test
  void togglesLightAndRejectsUnknownOrIncompatibleDevicesAtomically() {
    assertFalse(lightPower(home.getSnapshot()));

    assertEquals(CommandResult.success(), home.execute(new ToggleLight("living-light")));
    assertTrue(lightPower(home.getSnapshot()));

    HomeSnapshot beforeErrors = home.getSnapshot();
    CommandResult unknown = home.execute(new ToggleLight("kitchen-light"));
    assertFalse(unknown.ok());
    assertEquals(ErrorCode.UNKNOWN_DEVICE, unknown.code());

    CommandResult incompatibleLiving = home.execute(new ToggleLight("living-thermostat"));
    assertFalse(incompatibleLiving.ok());
    assertEquals(ErrorCode.INCOMPATIBLE_DEVICE, incompatibleLiving.code());

    CommandResult incompatibleBedroom = home.execute(new ToggleLight("bedroom-thermostat"));
    assertFalse(incompatibleBedroom.ok());
    assertEquals(ErrorCode.INCOMPATIBLE_DEVICE, incompatibleBedroom.code());
    assertEquals(beforeErrors, home.getSnapshot());

    assertEquals(CommandResult.success(), home.execute(new ToggleLight("living-light")));
    assertFalse(lightPower(home.getSnapshot()));
  }

  @Test
  void flatAndNestedScenesSupportToggleLightWithAtomicValidation() {
    assertEquals(
        CommandResult.success(),
        home.executeScene(
            new SceneRequest(
                "toggle-twice",
                List.of(
                    new SetLightPower("living-light", true),
                    new ToggleLight("living-light"),
                    new ToggleLight("living-light")))));
    assertTrue(lightPower(home.getSnapshot()));

    HomeSnapshot beforeInvalidFlat = home.getSnapshot();
    CommandResult badFlat =
        home.executeScene(
            new SceneRequest(
                "bad-flat",
                List.of(
                    new ToggleLight("living-light"), new ToggleLight("living-thermostat"))));
    assertFalse(badFlat.ok());
    assertEquals(ErrorCode.INCOMPATIBLE_DEVICE, badFlat.code());
    assertEquals(1, badFlat.commandIndex());
    assertEquals(beforeInvalidFlat, home.getSnapshot());

    assertEquals(
        SceneResult.success(2),
        home.executeNestedScene(
            new NestedSceneRequest(
                "nested-toggle",
                List.of(new SceneReference("sub"), new ToggleLight("living-light")),
                Map.of("sub", List.of(new ToggleLight("living-light"))))));
    assertTrue(lightPower(home.getSnapshot()));

    HomeSnapshot beforeInvalidNested = home.getSnapshot();
    SceneResult badNested =
        home.executeNestedScene(
            new NestedSceneRequest(
                "bad-nested",
                List.of(new ToggleLight("living-light"), new SceneReference("sub")),
                Map.of("sub", List.of(new ToggleLight("missing")))));
    assertFalse(badNested.result().ok());
    assertEquals(ErrorCode.UNKNOWN_DEVICE, badNested.result().code());
    assertEquals(List.of(1, 0), badNested.result().commandPath());
    assertEquals(beforeInvalidNested, home.getSnapshot());
  }

  private static boolean lightPower(HomeSnapshot snapshot) {
    return snapshot.devices().stream()
        .filter(LightSnapshot.class::isInstance)
        .map(LightSnapshot.class::cast)
        .filter(device -> "living-light".equals(device.id()))
        .findFirst()
        .orElseThrow()
        .power();
  }
}

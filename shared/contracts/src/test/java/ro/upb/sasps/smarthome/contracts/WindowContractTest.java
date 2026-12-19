package ro.upb.sasps.smarthome.contracts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class WindowContractTest {
  @Test
  void acceptsValidWindowReadings() {
    WindowReading open = new WindowReading("living-window", true);
    assertEquals("living-window", open.sensorId());
    assertTrue(open.open());

    WindowReading closed = new WindowReading("living-window", false);
    assertFalse(closed.open());
  }

  @Test
  void rejectsInvalidWindowSensorIds() {
    assertThrows(IllegalArgumentException.class, () -> new WindowReading(null, true));
    assertThrows(IllegalArgumentException.class, () -> new WindowReading("", true));
    assertThrows(IllegalArgumentException.class, () -> new WindowReading("Bad ID", true));
    assertThrows(IllegalArgumentException.class, () -> new WindowReading(" living-window", true));
  }

  @Test
  void validatesWindowResultInvariants() {
    WindowResult zero = WindowResult.success(0);
    assertTrue(zero.result().ok());
    assertEquals(0, zero.executedCommands());

    WindowResult one = WindowResult.success(1);
    assertTrue(one.result().ok());
    assertEquals(1, one.executedCommands());

    WindowResult failure = WindowResult.failure(CommandResult.unknownDevice("missing"));
    assertFalse(failure.result().ok());
    assertEquals(0, failure.executedCommands());

    assertThrows(IllegalArgumentException.class, () -> WindowResult.success(2));
    assertThrows(IllegalArgumentException.class, () -> WindowResult.success(-1));
    assertThrows(
        IllegalArgumentException.class, () -> WindowResult.failure(CommandResult.success()));
    assertThrows(
        IllegalArgumentException.class,
        () -> new WindowResult(CommandResult.unknownDevice("missing"), 1));
    assertThrows(NullPointerException.class, () -> new WindowResult(null, 0));
  }
}

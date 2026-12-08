package ro.upb.sasps.smarthome.contracts;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Only public input constraints, never inventory lookup or orchestration. */
public final class ContractChecks {
  public static final double MIN_TEMPERATURE = 5.0;
  public static final double MAX_TEMPERATURE = 35.0;
  public static final int MAX_SCENE_COMMANDS = 50;
  public static final int MAX_SCENE_DEFINITIONS = 50;
  public static final int MAX_SCENE_DEPTH = 5;
  public static final int MAX_SCENE_NAME_LENGTH = 64;

  private static final BigDecimal MIN_EXACT_TEMPERATURE = BigDecimal.valueOf(MIN_TEMPERATURE);
  private static final BigDecimal MAX_EXACT_TEMPERATURE = BigDecimal.valueOf(MAX_TEMPERATURE);
  private static final String INVALID_TEMPERATURE =
      "temperature must be 5–35 Celsius in steps of 0.1";

  private ContractChecks() {}

  public static void requireDeviceId(String id) {
    requireId(id, "deviceId");
  }

  public static void requireSensorId(String id) {
    requireId(id, "sensorId");
  }

  public static void requireSceneId(String id) {
    requireId(id, "sceneId");
  }

  public static void requireSceneName(String name) {
    if (name == null || name.isBlank() || name.length() > MAX_SCENE_NAME_LENGTH) {
      throw new IllegalArgumentException("name must be nonblank and at most 64 characters");
    }
  }

  public static void requireSceneList(List<?> entries) {
    if (entries == null
        || entries.isEmpty()
        || entries.size() > MAX_SCENE_COMMANDS
        || entries.stream().anyMatch(Objects::isNull)) {
      throw new IllegalArgumentException("commands must contain 1–50 nonnull commands");
    }
  }

  public static String normalizeMemberName(String name) {
    if (name == null || !name.matches("[A-Za-z][A-Za-z0-9]{0,63}")) {
      throw new IllegalArgumentException("member name must match [A-Za-z][A-Za-z0-9]{0,63}");
    }
    return name.toLowerCase(Locale.ROOT);
  }

  private static void requireId(String id, String field) {
    if (id == null || !id.matches("[a-z][a-z0-9-]{0,63}")) {
      throw new IllegalArgumentException(field + " must match [a-z][a-z0-9-]{0,63}");
    }
  }

  public static void requireTemperature(double value) {
    if (!Double.isFinite(value)
        || value < MIN_TEMPERATURE
        || value > MAX_TEMPERATURE
        || exceedsTemperaturePrecision(BigDecimal.valueOf(value))) {
      throw new IllegalArgumentException(INVALID_TEMPERATURE);
    }
  }

  /** Validates a decimal input before it is converted to the Java device API's double. */
  public static void requireTemperature(BigDecimal value) {
    if (value.compareTo(MIN_EXACT_TEMPERATURE) < 0
        || value.compareTo(MAX_EXACT_TEMPERATURE) > 0
        || exceedsTemperaturePrecision(value)) {
      throw new IllegalArgumentException(INVALID_TEMPERATURE);
    }
  }

  private static boolean exceedsTemperaturePrecision(BigDecimal value) {
    return value.stripTrailingZeros().scale() > 1;
  }
}

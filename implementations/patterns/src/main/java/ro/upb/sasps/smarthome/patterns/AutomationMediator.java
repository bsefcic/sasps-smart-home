package ro.upb.sasps.smarthome.patterns;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Mediator that arbitrates competing automations targeting the same device using explicit priority
 * constraints ({@code SAFETY > RESTRICTION > AUTOMATION}). One instance belongs to one {@link
 * PatternsHome}, with no global state.
 */
final class AutomationMediator {
  private final Map<String, Map<String, AutomationPriority>> activeConstraints = new HashMap<>();

  void activateConstraint(String deviceId, String sourceId, AutomationPriority priority) {
    Objects.requireNonNull(deviceId, "deviceId");
    Objects.requireNonNull(sourceId, "sourceId");
    Objects.requireNonNull(priority, "priority");
    activeConstraints.computeIfAbsent(deviceId, ignored -> new HashMap<>()).put(sourceId, priority);
  }

  void releaseConstraint(String deviceId, String sourceId) {
    Objects.requireNonNull(deviceId, "deviceId");
    Objects.requireNonNull(sourceId, "sourceId");
    Map<String, AutomationPriority> deviceConstraints = activeConstraints.get(deviceId);
    if (deviceConstraints == null) {
      return;
    }
    deviceConstraints.remove(sourceId);
    if (deviceConstraints.isEmpty()) {
      activeConstraints.remove(deviceId);
    }
  }

  boolean isBlocked(String deviceId, String sourceId, AutomationPriority priority) {
    Objects.requireNonNull(deviceId, "deviceId");
    Objects.requireNonNull(sourceId, "sourceId");
    Objects.requireNonNull(priority, "priority");
    Map<String, AutomationPriority> deviceConstraints = activeConstraints.get(deviceId);
    if (deviceConstraints == null) {
      return false;
    }
    for (Map.Entry<String, AutomationPriority> entry : deviceConstraints.entrySet()) {
      if (!entry.getKey().equals(sourceId) && entry.getValue().rank() > priority.rank()) {
        return true;
      }
    }
    return false;
  }

  boolean submit(String deviceId, String sourceId, AutomationPriority priority, Command command) {
    Objects.requireNonNull(command, "command");
    if (isBlocked(deviceId, sourceId, priority)) {
      return false;
    }
    command.execute();
    return true;
  }
}

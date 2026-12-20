package ro.upb.sasps.smarthome.patterns;

import java.util.Objects;

/**
 * Restriction collaborator that registers or releases a {@link AutomationPriority#RESTRICTION}
 * constraint on a target light inside {@link AutomationMediator}.
 */
final class QuietModeRestriction {
  private static final String SOURCE_ID = "quiet-mode";

  private final String deviceId;
  private final AutomationMediator mediator;

  QuietModeRestriction(String deviceId, AutomationMediator mediator) {
    this.deviceId = Objects.requireNonNull(deviceId, "deviceId");
    this.mediator = Objects.requireNonNull(mediator, "mediator");
  }

  void setEnabled(boolean enabled) {
    if (enabled) {
      mediator.activateConstraint(deviceId, SOURCE_ID, AutomationPriority.RESTRICTION);
    } else {
      mediator.releaseConstraint(deviceId, SOURCE_ID);
    }
  }
}

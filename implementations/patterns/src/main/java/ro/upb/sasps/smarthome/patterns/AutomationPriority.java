package ro.upb.sasps.smarthome.patterns;

/** Priority hierarchy used by {@link AutomationMediator} to resolve conflicting automations. */
enum AutomationPriority {
  AUTOMATION(1),
  RESTRICTION(2),
  SAFETY(3);

  private final int rank;

  AutomationPriority(int rank) {
    this.rank = rank;
  }

  int rank() {
    return rank;
  }
}

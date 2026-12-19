package ro.upb.sasps.smarthome.contracts;

public record WindowReading(String sensorId, boolean open) {
  public WindowReading {
    ContractChecks.requireSensorId(sensorId);
  }
}

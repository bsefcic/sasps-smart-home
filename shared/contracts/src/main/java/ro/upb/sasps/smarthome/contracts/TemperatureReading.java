package ro.upb.sasps.smarthome.contracts;

public record TemperatureReading(String sensorId, double temperature) {
  public TemperatureReading {
    ContractChecks.requireSensorId(sensorId);
    ContractChecks.requireTemperature(temperature);
  }
}

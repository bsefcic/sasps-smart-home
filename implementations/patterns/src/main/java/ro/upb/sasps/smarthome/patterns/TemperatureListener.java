package ro.upb.sasps.smarthome.patterns;

interface TemperatureListener {
  /** Returns the number of commands run for this reading. */
  int onTemperatureReading(double temperature);
}

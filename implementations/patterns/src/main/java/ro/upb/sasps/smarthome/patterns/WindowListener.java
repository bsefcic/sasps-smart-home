package ro.upb.sasps.smarthome.patterns;

@FunctionalInterface
interface WindowListener {
  int onWindowChanged(boolean open);
}

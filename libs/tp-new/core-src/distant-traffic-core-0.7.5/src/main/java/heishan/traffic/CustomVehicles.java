package heishan.traffic;

// Standalone adapter. The Minecraft client supplies the actual custom-vehicle registry.
final class CustomVehicles {
    record Model(double length) {}
    static TrafficVehicle select(TrafficVehicle builtIn,double choice) {
        return builtIn;
    }
}

package heishan.traffic;
final class MillenniumCollision {
    record Length(double front,double rear) {}
    static Length length(TrafficVehicle vehicle) {
        double half=vehicle.length()/2;
        return new Length(half,half);
    }
}

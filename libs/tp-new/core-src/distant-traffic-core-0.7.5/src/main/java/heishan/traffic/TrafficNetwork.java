package heishan.traffic;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

final class TrafficNetwork {
    static final int DEFAULT_PEDESTRIANS = 16;

    record Point(double x, double y, double z) {
        double distance(Point other) { return Math.hypot(x - other.x, z - other.z); }
    }
    record Road(String id, List<Point> points, double width, double minSpeed, double maxSpeed, double density,
                boolean oneWay, int lanes, List<TrafficVehicle> pool, int pedestrians) {}
    record Node(long x, long y, long z) {
        static Node of(Point p) { return new Node(Math.round(p.x * 2), Math.round(p.y * 2), Math.round(p.z * 2)); }
    }
    interface Vehicles {
        void car(double x, double y, double z, double forwardX, double forwardZ, double slope,
                 double distance, float strength, TrafficVehicle vehicle, boolean warm);
    }
    static final TrafficNetwork EMPTY = new TrafficNetwork(List.of(),List.of(),Set.of(),RoadStandard.DEFAULT);
    final TrafficSimulation simulation;
    final List<RoadTopology.Leg> legs;
    final DividedJunctions junctionLayout;
    final int roadCount;
    final List<Road> roads, pedestrianRoads;
    final List<CityNames.Name> names;

    TrafficNetwork(List<Road> roads, List<CityNames.Name> names, Set<Node> ramps, RoadStandard standard) {
        this(roads,names,ramps,Set.of(),standard);
    }

    TrafficNetwork(List<Road> roads,List<CityNames.Name> names,Set<Node> ramps,Set<Node> unsignaled,RoadStandard standard) {
        this.roads = List.copyOf(roads);
        this.names = names;
        this.roadCount = roads.size();
        this.pedestrianRoads = roads.stream().filter(r -> r.pedestrians>0).toList();
        this.legs = RoadTopology.split(roads);
        junctionLayout = new DividedJunctions(legs,ramps);
        var active = roads.stream().allMatch(r->r.density()>0) ? junctionLayout
            : new DividedJunctions(legs.stream().filter(l->l.road().density()>0).toList(),ramps);
        this.simulation = new TrafficSimulation(new TrafficLanes(legs,ramps,unsignaled,standard,active));
    }

    static TrafficNetwork read(Path file, String folder) throws IOException {
        if (!Files.isRegularFile(file)) return EMPTY;
        if (Files.size(file) > 16_000_000) throw new IOException("Traffic export is too large");
        try (var source = Files.newBufferedReader(file)) {
            JsonObject data = JsonParser.parseReader(source).getAsJsonObject();
            if (!"heishan-traffic".equals(data.get("format").getAsString()) || data.get("version").getAsInt() != 1
                || !folder.equals(data.get("world").getAsString())
                || !"minecraft:overworld".equals(data.get("dimension").getAsString())) {
                throw new IOException("Traffic export belongs to another world or format");
            }
            var standard = RoadStandard.current;
            List<Road> roads = new ArrayList<>();
            for (var entry : data.getAsJsonArray("routes")) {
                var route = entry.getAsJsonObject();
                if (route.has("editor_enabled") && !route.get("editor_enabled").getAsBoolean()) continue;
                double width = route.get("width").getAsDouble();
                double speed = route.get("speed_kmh").getAsDouble() / 3.6;
                if (!Double.isFinite(width) || width < 1 || width > 208 ||
                    !Double.isFinite(speed) || speed < 2 || speed > 40) throw new IOException("Invalid road dimensions");
                double density = route.has("vehicles_per_km") ? route.get("vehicles_per_km").getAsDouble() :
                    (speed < 10 ? 9 : speed < 15 ? 17 : speed < 21 ? 30 : 12);
                if (!Double.isFinite(density) || density < 0 || density > 60) throw new IOException("Invalid traffic density");
                double minSpeed = route.has("min_speed_kmh") ? route.get("min_speed_kmh").getAsDouble() / 3.6 : speed;
                double maxSpeed = route.has("max_speed_kmh") ? route.get("max_speed_kmh").getAsDouble() / 3.6 : speed;
                if (!Double.isFinite(minSpeed) || !Double.isFinite(maxSpeed)
                    || minSpeed < 2 || maxSpeed > 40 || minSpeed > maxSpeed)
                    throw new IOException("Invalid traffic speed range");
                boolean oneWay = route.has("one_way") && route.get("one_way").getAsBoolean();
                double laneValue = route.has("lanes_per_direction") ? route.get("lanes_per_direction").getAsDouble() : 1;
                if (!(laneValue >= 1 && laneValue <= 8 && laneValue == Math.floor(laneValue)))
                    throw new IOException("Invalid traffic lane count");
                int lanes = (int) laneValue;
                width = (oneWay ? lanes : 2*lanes) * (standard.laneWidth()+1) - 1;
                List<TrafficVehicle> pool = new ArrayList<>();
                if (route.has("vehicles")) {
                    for (var value : route.getAsJsonArray("vehicles")) {
                        var model = TrafficVehicle.fromRoute(value.getAsString());
                        if (model == null) throw new IOException("Unknown special road vehicle: " + value);
                        if (!pool.contains(model)) pool.add(model);
                    }
                    if (pool.isEmpty()) throw new IOException("Empty special road vehicle selection");
                } else if (route.has("vehicle") && !route.get("vehicle").isJsonNull()) {
                    var model = TrafficVehicle.fromRoute(route.get("vehicle").getAsString());
                    if (model != null) pool.add(model);
                }
                List<Point> points = new ArrayList<>();
                for (var item : route.getAsJsonArray("points")) {
                    var pos = item.getAsJsonArray();
                    Point p = new Point(pos.get(0).getAsDouble(), pos.get(1).getAsDouble(), pos.get(2).getAsDouble());
                    if (!Double.isFinite(p.x) || !Double.isFinite(p.y) || !Double.isFinite(p.z)
                        || Math.abs(p.x) > 30_000_000 || Math.abs(p.z) > 30_000_000 || p.y < -64 || p.y > 320)
                        throw new IOException("Invalid route coordinate");
                    if (points.isEmpty() || points.get(points.size() - 1).distance(p) > .001) points.add(p);
                }
                int pedestrians=route.has("pedestrians_per_km")?route.get("pedestrians_per_km").getAsInt():DEFAULT_PEDESTRIANS;
                if (pedestrians<0 || pedestrians>100) throw new IOException("Invalid pedestrian density");
                if (route.has("median_left_hand") && route.get("median_left_hand").getAsBoolean() != standard.left())
                    Collections.reverse(points);
                if (points.size() >= 2) roads.add(new Road(route.get("id").getAsString(), points,
                    width, minSpeed, maxSpeed, density, oneWay, lanes, List.copyOf(pool), pedestrians));
            }
            return new TrafficNetwork(roads,CityNames.read(data.get("names")),nodeSet(data.get("ramps")),nodeSet(data.get("unsignaled_junctions")),standard);
        } catch (RuntimeException e) {
            throw new IOException("Invalid traffic JSON", e);
        }
    }

    static Set<Node> nodeSet(com.google.gson.JsonElement data) {
        var ramps = new HashSet<Node>();
        if (data==null || !data.isJsonArray()) return ramps;
        for (var item : data.getAsJsonArray()) {
            if (!item.isJsonObject()) continue;
            var point = item.getAsJsonObject().get("point");
            if (point==null || !point.isJsonArray() || point.getAsJsonArray().size()<3) continue;
            var xyz = point.getAsJsonArray();
            ramps.add(Node.of(new Point(xyz.get(0).getAsDouble(),xyz.get(1).getAsDouble(),xyz.get(2).getAsDouble())));
        }
        return ramps;
    }

    interface Visitor {
        void car(TrafficSimulation.Car car, double distance);
    }

    // Roof carry, theft and occupants follow this identity across junctions.
    record VehicleKey(TrafficNetwork network, long id) {}

    void visit(Point camera, double far, Visitor visitor) {
        double rangeSq = far*far;
        for (var car : simulation.cars) {
            var pose = car.render;
            double dx = pose.x-camera.x, dz = pose.z-camera.z;
            double distanceSq = dx*dx+dz*dz;
            if (distanceSq<=rangeSq && car.strength>.005f) visitor.car(car,Math.sqrt(distanceSq));
        }
    }

    void vehicles(Point camera, double far, Vehicles vehicles) {
        visit(camera,far,(car,distance)->{
            var p = car.render;
            vehicles.car(p.x,p.y,p.z,p.fx,p.fz,p.slope,distance,car.strength,car.vehicle,car.warm);
        });
    }

    static double fraction(long seed) {
        seed = (seed ^ (seed >>> 30)) * 0xbf58476d1ce4e5b9L;
        seed = (seed ^ (seed >>> 27)) * 0x94d049bb133111ebL;
        return ((seed ^ (seed >>> 31)) >>> 11) * 0x1.0p-53;
    }

}

package heishan.traffic;

import java.util.HashMap;
import java.util.Map;

final class TrafficVehicle {
    static final TrafficVehicle SANTANA = new TrafficVehicle("santana", "santana", Shape.CAR, 0xa9bdc5);
    static final TrafficVehicle SANTANA_BLACK = new TrafficVehicle("santana_black", "santana", Shape.CAR, 0x383b42);
    static final TrafficVehicle CIVIC = new TrafficVehicle("honda_civic", "honda_civic", Shape.CAR, 0x9d9e98);
    static final TrafficVehicle VAN = new TrafficVehicle("box_o", "box_o", Shape.VAN, 0xc2c7c5);
    static final TrafficVehicle BUS = new TrafficVehicle("bus", "bus", Shape.BUS, 0x517d83);
    static final TrafficVehicle GOODS = new TrafficVehicle("goods_o", "goods_o", Shape.TRUCK, 0xaabac0);
    static final TrafficVehicle GOODS_BLUE = new TrafficVehicle("goods_o_blue", "goods_o", Shape.TRUCK, 0x56758c);
    static final TrafficVehicle GOODS_GREEN = new TrafficVehicle("goods_o_green", "goods_o", Shape.TRUCK, 0x628477);
    static final TrafficVehicle TRUCK = new TrafficVehicle("truck", "truck", Shape.TRACTOR, 0xa3544a);
    static final TrafficVehicle CONTAINER = new TrafficVehicle("container", "container", Shape.TRAILER, 0x63888a);
    static final TrafficVehicle CONTAINER_RED = new TrafficVehicle("container_red", "container", Shape.TRAILER, 0x965a4e);
    static final TrafficVehicle CONTAINER_YELLOW = new TrafficVehicle("container_yellow", "container", Shape.TRAILER, 0xaf9353);
    static final TrafficVehicle CONTAINER_GREEN = new TrafficVehicle("container_green", "container", Shape.TRAILER, 0x5a7958);
    static final TrafficVehicle CONTAINER_ROYAL_BLUE = new TrafficVehicle("container_royal_blue", "container", Shape.TRAILER, 0x4b6399);
    static final TrafficVehicle CONTAINER_ORANGE = new TrafficVehicle("container_orange", "container", Shape.TRAILER, 0xb17953);
    static final TrafficVehicle RIPLEY = new TrafficVehicle("ripley", "ripley", Shape.AIRPORT_TUG, 0xc8c6b6);
    static final TrafficVehicle FORKLIFT = new TrafficVehicle("forklift", "forklift", Shape.FORKLIFT, 0xc39944);

    static final TrafficVehicle SANTANA_BURGUNDY = new TrafficVehicle("santana_burgundy", "santana", Shape.CAR, 0x762c39);
    static final TrafficVehicle SANTANA_POLICE = new TrafficVehicle("santana_police", "santana", Shape.CAR, 0xabb4bf);
    static final TrafficVehicle CIVIC_RED = new TrafficVehicle("honda_civic_red", "honda_civic", Shape.CAR, 0xa24242);
    static final TrafficVehicle CIVIC_SILVER = new TrafficVehicle("honda_civic_silver", "honda_civic", Shape.CAR, 0xb6bbbf);
    static final TrafficVehicle CONTAINER_BLUE = new TrafficVehicle("container_blue", "container", Shape.TRAILER, 0x416b94);
    enum Shape {
        CAR(5.1), VAN(4.5), BUS(12.4), TRUCK(6.2), TRACTOR(7.3),
        TRAILER(16.4), AIRPORT_TUG(8.8), FORKLIFT(3.7);

        final double length;
        Shape(double length) { this.length = length; }
    }

    // Passenger cars dominate the street mix. Industrial equipment is selected per road.
    private static final TrafficVehicle[] STREET = {
        SANTANA, CIVIC_RED, SANTANA_BLACK, CIVIC_SILVER, SANTANA_BURGUNDY, CIVIC, SANTANA_POLICE,
        SANTANA, CIVIC, SANTANA_BLACK, VAN, SANTANA, CIVIC, SANTANA_BLACK, VAN,
        BUS, SANTANA, CIVIC, GOODS, SANTANA_BLACK, CIVIC, GOODS_BLUE, BUS,
        SANTANA, CIVIC, GOODS_GREEN, CIVIC, CIVIC, CONTAINER, SANTANA_BLACK
    };
    private static final TrafficVehicle[] CONTAINERS = {CONTAINER, CONTAINER_RED, CONTAINER_YELLOW,
        CONTAINER_GREEN, CONTAINER_ROYAL_BLUE, CONTAINER_ORANGE, CONTAINER_BLUE};
    private static final Map<String, TrafficVehicle> BY_ID = new HashMap<>();
    private static final TrafficVehicle[] BUILTIN = {SANTANA, SANTANA_BLACK, CIVIC, VAN, BUS, GOODS, GOODS_BLUE, GOODS_GREEN, TRUCK, CONTAINER, CONTAINER_RED, CONTAINER_YELLOW, CONTAINER_GREEN, CONTAINER_ROYAL_BLUE, CONTAINER_ORANGE, SANTANA_BURGUNDY, SANTANA_POLICE, CIVIC_RED, CIVIC_SILVER, CONTAINER_BLUE, RIPLEY, FORKLIFT};
    static TrafficVehicle[] builtins() { return BUILTIN; }
    static {
        for (var vehicle : BUILTIN) BY_ID.put(vehicle.texture, vehicle);
    }

    final String texture, model;
    final Shape shape;
    final int color;
    final CustomVehicles.Model custom;
    private TrafficVehicle(String texture, String model, Shape shape, int color) {
        this(texture,model,shape,color,null);
    }

    private TrafficVehicle(String texture,String model,Shape shape,int color,CustomVehicles.Model custom) {
        this.texture=texture;
        this.model=model;
        this.shape=shape;
        this.color=color;
        this.custom=custom;
    }

    static TrafficVehicle custom(String id,Shape shape,int color,CustomVehicles.Model model) {
        return new TrafficVehicle(id,id,shape,color,model);
    }

    String meshName() { return this == SANTANA_POLICE ? texture : model; }

    String textureName(boolean lightsOn, long tick) {
        if (custom != null) return texture;
        if (!lightsOn) return texture + "_off";
        if (this != SANTANA_POLICE) return texture;
        int beat = Math.floorMod(tick, 16);
        if (beat % 8 == 0 || beat % 8 == 3) return texture + (beat < 8 ? "_red" : "_blue");
        return texture + "_gap";
    }

    double length() { return custom==null?shape.length:Math.max(shape.length,custom.length()); }

    static TrafficVehicle fromRoute(String id) { return BY_ID.get(id); }

    static TrafficVehicle street(double choice) {
        double slot = choice * STREET.length;
        int index = (int)slot;
        double variant = slot - index;
        if (STREET[index] == SANTANA_POLICE && variant >= .15) return SANTANA;
        if (STREET[index] == CONTAINER) return CONTAINERS[(int)(variant * CONTAINERS.length)];
        if (index == 26 && variant < .40) return TRUCK;
        return STREET[index];
    }

    static double headway(TrafficVehicle vehicle) {
        return (vehicle == null ? Shape.TRAILER.length : vehicle.shape.length) + 1.8;
    }
}

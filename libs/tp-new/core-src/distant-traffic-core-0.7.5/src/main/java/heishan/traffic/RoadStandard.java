package heishan.traffic;

import java.io.IOException;
import java.nio.file.*;
import java.util.Properties;

/** One road standard per Minecraft instance, shared with the desktop planner. */
record RoadStandard(boolean left, double laneWidth) {
    static final RoadStandard DEFAULT = new RoadStandard(false, 3);
    static volatile RoadStandard current = DEFAULT;
    static Path file() { return Path.of(".").resolve("road-standard.properties"); }

    static RoadStandard read() throws IOException {
        if (!Files.isRegularFile(file())) return DEFAULT;
        Properties values = new Properties();
        try (var reader = Files.newBufferedReader(file())) { values.load(reader); }
        String side = values.getProperty("side", "right");
        double width = Double.parseDouble(values.getProperty("lane_width", "3"));
        if (!(width >= 1 && width <= 12) || !(side.equals("left") || side.equals("right")))
            throw new IllegalArgumentException("Invalid road standard");
        return new RoadStandard(side.equals("left"), width);
    }

    void save() throws IOException {
        Path target = file();
        Files.createDirectories(target.getParent());
        Path tmp = Files.createTempFile(target.getParent(), ".road-standard-", ".tmp");
        try {
            Files.writeString(tmp, "side=" + (left ? "left" : "right") + "\nlane_width=" + laneWidth + "\n");
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            current = this;
        } finally { Files.deleteIfExists(tmp); }
    }

    double offset(boolean oneWay, int lanes, double rank) {
        int index = Math.min(lanes - 1, (int)(rank * lanes));
        double lane = oneWay ? index - (lanes - 1) * .5 : index + .5;
        return (left ? -1 : 1) * lane * (laneWidth + 1);
    }
}

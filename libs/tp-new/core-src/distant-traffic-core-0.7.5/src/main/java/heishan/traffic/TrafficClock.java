package heishan.traffic;

/** Continuous render-time clock, independent of the server tick schedule. */
final class TrafficClock {
    private long previous;
    private double seconds;
    private boolean started;
    private boolean wasPaused;

    void reset() { started = false; }

    double sample(long now, long worldTicks, boolean paused) {
        if (!started) {
            seconds = worldTicks / 20.0;
            started = true;
        } else if (!paused && !wasPaused) {
            // A window stall should not teleport vehicles when rendering resumes.
            seconds += Math.min(.10, Math.max(0, (now - previous) * 1e-9));
        }
        previous = now;
        wasPaused = paused;
        return seconds;
    }
}

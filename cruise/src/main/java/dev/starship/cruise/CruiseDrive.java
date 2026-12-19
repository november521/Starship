package dev.starship.cruise;

import dev.starship.core.geometry.Pose;

/** All speed and distance limits are supplied by the ship type. One tick is 1/20 s. */
public record CruiseDrive(int speed, int minDistance, int maxDistance, int preloadTicks, int waitTicks) {
    public CruiseDrive {
        if (speed <= 0 || minDistance < 1 || maxDistance < minDistance || maxDistance > 60_000_000
                || preloadTicks < 1 || waitTicks < 1) throw new IllegalArgumentException("Invalid cruise limits");
    }

    public boolean accepts(double distance) {
        // Allow rounding from adding a rotated vector to an origin near the world border.
        return distance >= minDistance - 1e-7 && distance <= maxDistance + 1e-7;
    }

    public static Pose ahead(Pose from, int blocks) {
        double yaw = Math.toRadians(from.yaw());
        return new Pose(from.x() - Math.sin(yaw) * blocks, from.y(),
                from.z() + Math.cos(yaw) * blocks, from.yaw());
    }
}

package dev.starship.space.motion;

import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import java.util.Objects;

/**
 * Rigid motion of a level space between two accepted world poses.
 * Share one instance across all supported points for the same step.
 * The caller decides which bodies are supported and resolves their own movement.
 */
public final class SpaceMotion {
    private final Pose before;
    private final Pose after;
    private final double yawDeltaDegrees;
    private final double cos;
    private final double sin;

    public SpaceMotion(Pose before, Pose after) {
        this.before = Objects.requireNonNull(before, "before");
        this.after = Objects.requireNonNull(after, "after");
        double turn = Math.IEEEremainder(after.yaw() % 360 - before.yaw() % 360, 360);
        if (turn == 0) {
            yawDeltaDegrees = 0; // Normalize negative zero for equivalent headings.
            cos = 1;
            sin = 0;
        } else {
            yawDeltaDegrees = turn == 180 ? -180 : turn;
            double radians = Math.toRadians(yawDeltaDegrees);
            cos = Math.cos(radians);
            sin = Math.sin(radians);
        }
    }

    /** Shortest signed turn in degrees, in [-180, 180). */
    public double yawDeltaDegrees() {
        return yawDeltaDegrees;
    }

    /**
     * World position of the same local point after the step.
     * Equivalent to after.world(before.local(worldPoint)) with one shared rotation.
     */
    public Point carry(Point worldPoint) {
        Objects.requireNonNull(worldPoint, "worldPoint");
        if (yawDeltaDegrees == 0) {
            if (before.equals(after)) return worldPoint;
            return new Point(worldPoint.x() + (after.x() - before.x()),
                    worldPoint.y() + (after.y() - before.y()),
                    worldPoint.z() + (after.z() - before.z()));
        }
        double x = worldPoint.x() - before.x();
        double z = worldPoint.z() - before.z();
        return new Point(after.x() + x * cos - z * sin,
                worldPoint.y() + (after.y() - before.y()),
                after.z() + x * sin + z * cos);
    }
}

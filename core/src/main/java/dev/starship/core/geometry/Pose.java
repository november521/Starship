package dev.starship.core.geometry;

/** The hull stays level. Positive yaw turns from +Z towards -X, in degrees. */
public record Pose(double x, double y, double z, double yaw) {
    public Pose {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z) || !Double.isFinite(yaw)) {
            throw new IllegalArgumentException("Non-finite pose");
        }
    }

    public Point world(Point local) {
        double radians = Math.toRadians(yaw);
        double c = Math.cos(radians);
        double s = Math.sin(radians);
        return new Point(x + local.x() * c - local.z() * s, y + local.y(), z + local.x() * s + local.z() * c);
    }

    public Point local(Point world) {
        double dx = world.x() - x;
        double dz = world.z() - z;
        double radians = Math.toRadians(yaw);
        double c = Math.cos(radians);
        double s = Math.sin(radians);
        return new Point(dx * c + dz * s, world.y() - y, dz * c - dx * s);
    }
}

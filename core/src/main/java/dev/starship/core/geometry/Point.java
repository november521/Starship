package dev.starship.core.geometry;

/** A position in metres. Local deck axes at yaw 0 are +X port, +Y up, +Z forward. */
public record Point(double x, double y, double z) {
    public Point {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            throw new IllegalArgumentException("Non-finite point");
        }
    }
}

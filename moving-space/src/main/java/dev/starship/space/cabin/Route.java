package dev.starship.space.cabin;

import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;

/** Evaluate from the immutable start to avoid accumulating rounding error. 20 Hz. */
public enum Route {
    LINE(256 + 80 + 300), ORBIT(600), TURN(600), SHUTTLE(200);

    public final int ticks;
    Route(int ticks) { this.ticks = ticks; }

    public Pose at(Pose origin, int tick) {
        int t = Math.clamp(tick, 0, ticks);
        if (this == SHUTTLE) {
            if (t == ticks) return origin;
            double shift = 6 * (1 - Math.cos(2 * Math.PI * t / ticks));
            var p = origin.world(new Point(-shift, 0, 0));
            return new Pose(p.x(), p.y(), p.z(), origin.yaw());
        }
        if (this == TURN) {
            if (t == ticks) return origin;
            return new Pose(origin.x(), origin.y(), origin.z(), origin.yaw() + .6 * t);
        }
        if (this == ORBIT) {
            if (t == 600) return origin;
            double angle = Math.toRadians(.6 * t);
            Point p = origin.world(new Point(-60 * Math.sin(angle), 0, 60 * (Math.cos(angle) - 1)));
            return new Pose(p.x(), p.y(), p.z(), origin.yaw() + .6 * t);
        }
        Point p = origin.world(new Point(0, Math.max(0, 40 - Math.abs(296 - t)) * .25, Math.min(256, t)));
        return new Pose(p.x(), p.y(), p.z(), origin.yaw() + Math.max(0, t - 336) * .6);
    }
}

package dev.starship.core.flight;

import dev.starship.core.controls.Keys;
import dev.starship.core.design.FlightLimits;
import dev.starship.core.geometry.Pose;

/** Velocity integration at a fixed 20 Hz. The start and end yaw straddle the travel direction. */
public record Flight(double speed, double lift, double turn) {
    public static final Flight STOP = new Flight(0, 0, 0);
    private static final double DT = 1.0 / 20;

    private static double approach(double from, double to, double acceleration) {
        double delta = acceleration * DT;
        return from + Math.clamp(to - from, -delta, delta);
    }

    public Flight step(int keys, FlightLimits limits) {
        if ((keys & Keys.BRAKE) != 0) return STOP;
        if (keys == 0 && equals(STOP)) return STOP;
        int forward = Keys.axis(keys, Keys.FORWARD, Keys.BACK);
        return new Flight(
                approach(speed, forward < 0 ? -limits.reverse() : forward * limits.forward(), limits.acceleration()),
                approach(lift, Keys.axis(keys, Keys.UP, Keys.DOWN) * limits.vertical(), limits.liftAcceleration()),
                approach(turn, Keys.axis(keys, Keys.RIGHT, Keys.LEFT) * limits.turn(), limits.turnAcceleration()));
    }

    public Pose advance(Pose pose) {
        double yaw = Math.IEEEremainder(pose.yaw() + turn * DT, 360);
        double mid = Math.toRadians(pose.yaw() + turn * DT / 2);
        return new Pose(pose.x() - Math.sin(mid) * speed * DT, pose.y() + lift * DT,
                pose.z() + Math.cos(mid) * speed * DT, yaw);
    }
}

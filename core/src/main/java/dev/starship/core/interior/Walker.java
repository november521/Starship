package dev.starship.core.interior;

import dev.starship.core.controls.Keys;
import dev.starship.core.geometry.Point;

/** Local movement at 20 Hz. Resolve axes separately so passengers can slide along a wall. */
public record Walker(Point feet, double velocity, boolean jumpHeld) {
    private static final double STRIDE = 0.19;
    private static final double JUMP = 0.36;
    private static final double GRAVITY = 0.076;

    public Walker(Point feet) {
        this(feet, 0, false);
    }

    public Walker step(int keys, double relativeYaw, double floor, Interior interior) {
        if (keys == 0 && !jumpHeld && feet.y() == floor) return this;
        double angle = Math.toRadians(relativeYaw);
        int along = Keys.axis(keys, Keys.FORWARD, Keys.BACK);
        int lateral = Keys.axis(keys, Keys.LEFT, Keys.RIGHT);
        double scale = STRIDE / Math.max(1, Math.hypot(along, lateral));
        double x = feet.x() + (lateral * Math.cos(angle) - along * Math.sin(angle)) * scale;
        double z = feet.z() + (along * Math.cos(angle) + lateral * Math.sin(angle)) * scale;
        boolean jump = (keys & Keys.UP) != 0;
        double v = jump && !jumpHeld && feet.y() == floor ? JUMP : velocity - GRAVITY;
        double y = Math.max(floor, feet.y() + v);
        if (!interior.clear(new Point(feet.x(), y, feet.z()))) {
            y = feet.y();
            v = 0;
        }
        if (!interior.clear(new Point(x, y, feet.z()))) x = feet.x();
        if (!interior.clear(new Point(x, y, z))) z = feet.z();
        return new Walker(new Point(x, y, z), y == floor ? 0 : v, jump);
    }
}

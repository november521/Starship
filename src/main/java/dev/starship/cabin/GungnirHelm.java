package dev.starship.cabin;

import dev.starship.core.controls.Keys;
import dev.starship.core.flight.Flight;
import dev.starship.core.geometry.Pose;

/** Only Gungnir uses a quarter-turn between the deck and bow. Inputs are held for
 * at most half a second. A rejected sweep needs a fresh instruction before retrying. */
final class GungnirHelm {
    static final float BOW = 90;
    private Flight motion = Flight.STOP;
    private int keys;
    private int expires;
    private int blocked = -1;

    void input(int now, int intent) {
        if (intent != blocked) blocked = -1;
        keys = intent;
        expires = now + Keys.TIMEOUT_TICKS;
    }

    boolean moving() { return !motion.equals(Flight.STOP); }

    void stop() {
        motion = Flight.STOP;
        keys = 0;
        blocked = -1;
    }

    void obstructed() {
        motion = Flight.STOP;
        blocked = keys;
    }

    Pose advance(int now, Pose grid) {
        return advance(now, grid, CabinPlan.GUNGNIR);
    }

    Pose advance(int now, Pose grid, CabinPlan plan) {
        if (now - expires >= 0) stop();
        if (keys == blocked) return grid;
        motion = motion.step(keys, plan.spec().limits());
        if (!moving()) return grid;
        if (plan.bowOffset == 0) return motion.advance(grid);
        var bow = new Pose(grid.x(), grid.y(), grid.z(), grid.yaw() + plan.bowOffset);
        var next = motion.advance(bow);
        return new Pose(next.x(), next.y(), next.z(), Math.IEEEremainder(next.yaw() - plan.bowOffset, 360));
    }
}

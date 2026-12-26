package dev.starship.cruise;

import dev.starship.core.geometry.Pose;
import java.util.function.Supplier;

/** A same-dimension, single-commit jump. The destination loads during charging.
 * Only the TRANSFER edge may relocate the ship. No duration depends on mileage. */
public final class JumpSequence {
    public static final int CHARGE = 60, STREAM = 30, ENTRY = 8, TIMEOUT = 600;
    public static final int MIN_DISTANCE = 128;
    public enum Phase { CHARGE, WAIT, ENTRY, EXIT, SYNC, DONE }

    private final Pose origin, destination;
    private Phase phase = Phase.CHARGE;
    private int ticks, waiting;
    private boolean committed;

    public JumpSequence(Pose origin, Pose destination) {
        double d = Voyage.distance(origin, destination);
        if (origin.y() != destination.y() || origin.yaw() != destination.yaw() || !Double.isFinite(d)
                || d < MIN_DISTANCE - 1e-7 || d > CruiseCourse.MAX_DISTANCE + 1e-7)
            throw new IllegalArgumentException("Invalid jump");
        this.origin = origin;
        this.destination = destination;
    }

    public Pose origin() { return origin; }
    public Pose destination() { return destination; }
    public Phase phase() { return phase; }
    public boolean committed() { return committed; }
    public int countdown() {
        return switch (phase) {
            case CHARGE -> CHARGE - ticks;
            case ENTRY -> STREAM - ticks;
            case EXIT -> STREAM - ENTRY - ticks;
            default -> 0;
        };
    }

    public Voyage.Action cancel() {
        if (committed || phase == Phase.DONE) return Voyage.Action.NONE;
        return finish(Voyage.Action.CANCELLED);
    }

    private Voyage.Action finish(Voyage.Action event) {
        phase = Phase.DONE;
        return event;
    }

    private void begin(Phase next) {
        phase = next;
        ticks = 0;
    }

    public Voyage.Action tick(Supplier<Voyage.Clearance> inspect, boolean crewSynced) {
        if (phase == Phase.DONE) return Voyage.Action.NONE;
        if (committed) {
            if (phase == Phase.EXIT && ++ticks < STREAM - ENTRY) return Voyage.Action.NONE;
            if (phase == Phase.EXIT) begin(Phase.SYNC);
            if (crewSynced) return finish(Voyage.Action.ARRIVED);
            return ++waiting >= TIMEOUT ? finish(Voyage.Action.SYNC_TIMEOUT) : Voyage.Action.NONE;
        }
        if (phase == Phase.CHARGE && ++ticks < CHARGE) return Voyage.Action.NONE;
        if (phase == Phase.ENTRY && ++ticks < ENTRY) return Voyage.Action.NONE;
        var clearance = inspect.get();
        if (clearance == Voyage.Clearance.BLOCKED) return finish(Voyage.Action.BLOCKED);
        if (clearance == Voyage.Clearance.PENDING) {
            if (phase == Phase.ENTRY) return finish(Voyage.Action.BLOCKED);
            begin(Phase.WAIT);
            return ++waiting >= TIMEOUT ? finish(Voyage.Action.TIMED_OUT) : Voyage.Action.NONE;
        }
        if (phase != Phase.ENTRY) {
            begin(Phase.ENTRY);
            return Voyage.Action.NONE;
        }
        committed = true;
        waiting = 0;
        begin(Phase.EXIT);
        return Voyage.Action.TRANSFER;
    }
}

package dev.starship.cruise;

import dev.starship.core.geometry.Pose;
import java.util.function.Supplier;

/** A single, level, point-to-point trip. The only authority to move the vessel is a TRANSFER edge. */
public final class Voyage {
    public enum Phase { CRUISING, APPROACH, WAITING, SYNCING, FINISHED }
    public enum Clearance { PENDING, BLOCKED, CLEAR }
    public enum Action { NONE, TRANSFER, ARRIVED, BLOCKED, TIMED_OUT, SYNC_TIMEOUT, CANCELLED }

    private final CruiseDrive drive;
    private final Pose origin;
    private final Pose destination;
    private final double distance;
    private final int duration;
    private int travelledTicks;
    private int waiting;
    private int syncing;
    private Phase phase = Phase.CRUISING;

    public static double distance(Pose origin, Pose destination) {
        return Math.hypot(destination.x() - origin.x(), destination.z() - origin.z());
    }

    public Voyage(CruiseDrive drive, Pose origin, Pose destination) {
        this.drive = drive;
        this.origin = origin;
        this.destination = destination;
        distance = distance(origin, destination);
        if (origin.y() != destination.y() || origin.yaw() != destination.yaw() || !drive.accepts(distance)) {
            throw new IllegalArgumentException("Invalid cruise leg");
        }
        duration = Math.max(1, (int) Math.ceil(distance * 20.0 / drive.speed() - 1e-7));
        if (duration <= drive.preloadTicks()) phase = Phase.APPROACH;
    }

    public Pose origin() { return origin; }
    public Pose destination() { return destination; }
    public Phase phase() { return phase; }
    public int remainingTicks() { return duration - travelledTicks; }
    public int speed() { return drive.speed(); }
    public double distance() { return distance; }
    public double remaining() { return remainingTicks() == 0 ? 0 : distance - travelledTicks * (drive.speed() / 20.0); }
    public boolean preparing() { return phase == Phase.APPROACH || phase == Phase.WAITING; }

    public Action cancel() {
        if (phase == Phase.SYNCING || phase == Phase.FINISHED) return Action.NONE;
        return finish(Action.CANCELLED);
    }

    private Action finish(Action result) {
        phase = Phase.FINISHED;
        return result;
    }

    /** Query the physical world only when the trip has elapsed, never along the virtual leg. */
    public Action tick(Supplier<Clearance> inspect, boolean crewReady) {
        if (phase == Phase.FINISHED) return Action.NONE;
        if (phase == Phase.SYNCING) {
            syncing++;
            if (crewReady && syncing >= 5) return finish(Action.ARRIVED);
            if (syncing >= drive.waitTicks()) return finish(Action.SYNC_TIMEOUT);
            return Action.NONE;
        }
        if (travelledTicks < duration) travelledTicks++;
        if (remainingTicks() > 0) {
            if (remainingTicks() <= drive.preloadTicks()) phase = Phase.APPROACH;
            return Action.NONE;
        }
        phase = Phase.WAITING;
        return switch (inspect.get()) {
            case PENDING -> ++waiting >= drive.waitTicks() ? finish(Action.TIMED_OUT) : Action.NONE;
            case BLOCKED -> finish(Action.BLOCKED);
            case CLEAR -> {
                phase = Phase.SYNCING;
                yield Action.TRANSFER;
            }
        };
    }
}

package dev.starship.cruise;

import dev.starship.core.geometry.Pose;

/** A level, continuous course. The caller checks every swept step before accepting it.
 * All distances refer to the leading edge of the hull, except distance to the target. */
public final class CruiseCourse {
    public static final int SLOW = 32, FAST = 64, HIGH = 256, ACCELERATION = 32;
    public static final int HIGH_ACCELERATION = 96, ASCENT = 16;
    public static final int AHEAD = 128;
    public static final int MAX_DISTANCE = 1_000_000;
    private final double acceleration, delta;
    private static final double BUFFER = 16;
    private final double bearing, ux, uz, turnRate, bowOffset;
    private final Pose target;
    private final boolean automatic;
    private final int limit;
    private double speed;
    private int clearTicks;
    private double rampLimit, pendingLimit;

    public CruiseCourse(Pose start, double bowOffset, double degreesPerSecond, int limit,
                        Pose target, boolean automatic) {
        if (limit != FAST && limit != SLOW && limit != HIGH || !(degreesPerSecond > 0 && degreesPerSecond <= 60)
                || !Double.isFinite(bowOffset)) throw new IllegalArgumentException("Invalid cruise drive");
        this.limit = limit;
        acceleration = limit == HIGH ? HIGH_ACCELERATION : ACCELERATION;
        delta = acceleration / 20;
        this.automatic = automatic;
        this.bowOffset = bowOffset;
        turnRate = degreesPerSecond / 20;
        if (target != null) {
            double d = Voyage.distance(start, target);
            if (start.y() != target.y() || !Double.isFinite(d) || d < 8 - 1e-7 || d > MAX_DISTANCE + 1e-7)
                throw new IllegalArgumentException("Invalid cruise destination");
            bearing = Math.toDegrees(Math.atan2(start.x() - target.x(), target.z() - start.z()));
        } else bearing = start.yaw() + bowOffset;
        // A waypoint specifies X/Z. The hull reaching it has already turned
        // onto the course, including the local deck-to-bow rotation.
        this.target = target == null ? null : new Pose(target.x(), start.y(), target.z(),
                Math.IEEEremainder(bearing - bowOffset, 360));
        ux = -Math.sin(Math.toRadians(bearing));
        uz = Math.cos(Math.toRadians(bearing));
    }

    public boolean automatic() { return automatic; }
    public int limit() { return limit; }
    public double speed() { return speed; }
    public Pose target() { return target; }
    public boolean high() { return limit == HIGH; }
    public double remaining(Pose pose) { return target == null ? Double.POSITIVE_INFINITY : Voyage.distance(pose, target); }
    public boolean arrived(Pose pose) { return remaining(pose) < 1e-5; }
    public Pose ahead(Pose pose, double distance) {
        return new Pose(pose.x() + ux * distance, pose.y(), pose.z() + uz * distance, pose.yaw());
    }

    /** At 64 m/s allow 64 for braking, 32 for latency, 16 buffer and one whole tick. */
    public static double required(double metresPerSecond) {
        return BUFFER + metresPerSecond * .55 + metresPerSecond * metresPerSecond / (2 * ACCELERATION);
    }

    public static double permitted(double distance) {
        return permitted(distance, FAST, ACCELERATION);
    }

    private static double permitted(double distance, int cap, double rate) {
        if (distance <= BUFFER) return 0;
        double margin = .55 * rate;
        return Math.min(cap, Math.sqrt(margin * margin + 2 * rate * (distance - BUFFER)) - margin);
    }

    /** Turns use the ship's own yaw limit. Never snap a long hull to a new orientation. */
    public Pose align(Pose pose) {
        double delta = Math.IEEEremainder(bearing - bowOffset - pose.yaw(), 360);
        if (Math.abs(delta) < 1e-4) return pose;
        return new Pose(pose.x(), pose.y(), pose.z(),
                Math.IEEEremainder(pose.yaw() + Math.clamp(delta, -turnRate, turnRate), 360));
    }

    /** Client visibility can only lower the independently computed server limit. */
    public Pose advance(Pose pose, double clearance, double viewLimit) {
        double remaining = remaining(pose);
        if (remaining < 1e-5) return pose;
        double ceiling = Math.min(limit, Math.min(permitted(clearance, limit, acceleration), Math.clamp(viewLimit, 0, limit)));
        // Avoid sub-pixel creeping into the buffer. A newly clear sample must be
        // backed by three more clear ticks, including after an extended standstill.
        if (clearance <= BUFFER + .1) ceiling = 0;
        if (ceiling <= rampLimit) {
            rampLimit = ceiling;
            clearTicks = 0;
        } else {
            pendingLimit = clearTicks == 0 ? ceiling : Math.min(pendingLimit, ceiling);
            if (++clearTicks == 4) {
                rampLimit = pendingLimit;
                clearTicks = 0;
            }
        }
        // Include a movement tick in the stopping distance to avoid bouncing over a waypoint.
        double arrivalLimit = Math.sqrt(delta * delta + 2 * acceleration * remaining) - delta;
        double desired = Math.min(rampLimit, arrivalLimit);
        speed = Math.clamp(desired, Math.max(0, speed - delta), speed + delta);
        if (speed < 1e-5) {
            speed = 0;
            return pose;
        }
        if (remaining <= speed / 20 + 1e-5) {
            speed = 0;
            return new Pose(target.x(), pose.y(), target.z(), pose.yaw());
        }
        return ahead(pose, speed / 20);
    }
}

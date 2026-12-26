package dev.starship.client;

import dev.starship.core.design.FlightLimits;
import dev.starship.core.geometry.Pose;

/** Client presentation only. The server's route, not the time spent drawing
 * frames, sets the horizon position. Keep one sample in reserve at speed so
 * coalesced packets don't cause a freeze followed by a double-speed frame. */
final class FlightMotion {
    private double x, z, previousX, previousZ;
    private double vx, vz, oldVx, oldVz;
    private double residualX, residualZ, oldResidualX, oldResidualZ;
    private float coverage, previousCoverage, power, previousPower, bank, previousBank;
    private boolean initialized;
    private int distance;
    private float progress, previousProgress;
    private final Pose[] manual = new Pose[6];
    private int cursor, samples, forward, lift;

    void reset() {
        initialized = false;
        residualX = residualZ = oldResidualX = oldResidualZ = 0;
        previousCoverage = coverage = 0;
        previousPower = power = previousBank = bank = 0;
        clearManual();
        remaining(-1);
    }

    void clearManual() {
        cursor = samples = forward = lift = 0;
    }

    // Manual position reports can be duplicated or batched. Measure net
    // travel over several ticks, never the distance of just the latest packet.
    void observe(Pose at, float bow, FlightLimits limits) {
        if (samples > 0) {
            var old = manual[samples == manual.length ? cursor : 0];
            double dx = at.x() - old.x(), dz = at.z() - old.z(), dy = at.y() - old.y();
            if (dx * dx + dz * dz + dy * dy > 256) {
                clearManual(); // teleport or a correction, not a helm manoeuvre
            } else {
                double angle = Math.toRadians(bow);
                double speed = (dz * Math.cos(angle) - dx * Math.sin(angle)) * 20 / samples;
                forward = (int)Math.round(Math.clamp(speed, -limits.reverse(), limits.forward()));
                lift = (int)Math.round(Math.clamp(dy * 20 / samples, -limits.vertical(), limits.vertical()));
            }
        }
        manual[cursor] = at;
        cursor = (cursor + 1) % manual.length;
        samples = Math.min(samples + 1, manual.length);
    }

    int forward() { return forward; }
    int lift() { return lift; }

    // The remaining distance is sent every four ticks. Fill only confirmed
    // ground, without estimating an ETA or advancing during an open course.
    void remaining(int metres) {
        if (metres < 0) {
            distance = 0;
            previousProgress = progress = 0;
            return;
        }
        if (distance == 0) distance = metres;
        if (distance == 0) return;
        previousProgress = progress;
        float target = Math.max(progress, 1f - (float)metres / distance);
        progress = metres == 0 ? 1 : approach(progress, target, .34f);
    }

    float progress(float f) {
        return distance == 0 ? -1 : previousProgress + (progress - previousProgress) * f;
    }

    void step(double tx, double tz, double metresPerTick, boolean virtual, float target, float turn) {
        previousPower = power;
        power = approach(power, (float)Math.clamp(metresPerTick / 12.8, 0, 1), .19f);
        previousBank = bank;
        bank = approach(bank, Math.clamp(turn, -1, 1), .13f);
        previousCoverage = coverage;
        coverage = Math.clamp(target, coverage - .028f, coverage + .036f);

        double dx = tx - x, dz = tz - z;
        double gap = Math.hypot(dx, dz);
        oldResidualX = residualX;
        oldResidualZ = residualZ;
        if (!initialized || gap > 256) {
            residualX = residualZ = oldResidualX = oldResidualZ = 0;
        } else if (!virtual) {
            // A warm endpoint can acknowledge the stop in one tick. Finish
            // easing only the remaining scenery offset in the live frame.
            residualX = Math.abs(residualX) < .025 ? 0 : residualX * .54;
            residualZ = Math.abs(residualZ) < .025 ? 0 : residualZ * .54;
        }
        if (!initialized || !virtual || gap > 256) {
            x = previousX = tx;
            z = previousZ = tz;
            oldVx = oldVz = vx = vz = 0;
            initialized = true;
            return;
        }
        previousX = x;
        previousZ = z;
        oldVx = vx;
        oldVz = vz;
        // For a normal report the gap is two steps, one queued and one new.
        // Keep some headroom even when two packets are late. A burst of
        // reports after a long frame must not turn into a multi-speed lurch.
        double advance = Math.min(.82 * gap, metresPerTick * .64 + gap * .18);
        if (metresPerTick < .001) advance = gap < .025 ? gap : gap * .46;
        else advance = Math.min(advance, 1.45 * metresPerTick);
        double ratio = gap < 1e-8 ? 1 : advance / gap;
        x += dx * ratio;
        z += dz * ratio;
        vx = x - previousX;
        vz = z - previousZ;
        residualX = x - tx;
        residualZ = z - tz;
    }

    // Monotone Hermite interpolation. A turn, stop or duplicate position can
    // never send the scenery a few pixels backwards.
    private static double sample(double start, double end, double before, double speed, float f) {
        if (speed == 0) return end;
        double tangent = before * speed > 0 ? 2 * before * speed / (before + speed) : 0;
        return start + (end - start) * f + (tangent - speed) * f * (1 - f) * (1 - f);
    }

    private static float approach(float value, float target, float rate) {
        return Math.abs(value - target) < .0001f ? target : value + (target - value) * rate;
    }

    double x(float partial) { return sample(previousX, x, oldVx, vx, partial); }
    double z(float partial) { return sample(previousZ, z, oldVz, vz, partial); }
    double residualX(float f) { return oldResidualX + (residualX - oldResidualX) * f; }
    double residualZ(float f) { return oldResidualZ + (residualZ - oldResidualZ) * f; }
    float coverage(float partial) { return ease(previousCoverage + (coverage - previousCoverage) * partial); }
    float power(float partial) { return previousPower + (power - previousPower) * partial; }
    float bank(float partial) { return previousBank + (bank - previousBank) * partial; }
    static float ease(float x) {
        float f = Math.clamp(x, 0, 1);
        return f * f * (3 - 2 * f);
    }
}

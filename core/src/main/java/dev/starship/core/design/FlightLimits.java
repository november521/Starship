package dev.starship.core.design;

/** Speeds, then accelerations. Units: metres, degrees, seconds. */
public record FlightLimits(double forward, double reverse, double vertical, double turn,
                           double acceleration, double liftAcceleration, double turnAcceleration) {
    public FlightLimits {
        for (double value : new double[]{forward, reverse, vertical, turn, acceleration, liftAcceleration, turnAcceleration}) {
            if (!Double.isFinite(value) || value <= 0) {
                throw new IllegalArgumentException("Rates must be positive and finite");
            }
        }
    }
}

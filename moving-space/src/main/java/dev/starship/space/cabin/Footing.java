package dev.starship.space.cabin;

/**
 * Dry contact properties at the start or end of a step. The sampler belongs to one walker
 * so hosts can resolve contextual material properties without introducing game types here.
 */
public record Footing(double friction, double speed, double jump, double bounce, boolean sticky, Climb climb) {
    public static final Footing PLAIN = new Footing(.6, 1, 1, 0, false, Climb.NONE);
    public enum Climb { NONE, LADDER, SCAFFOLD }

    public Footing {
        if (!Double.isFinite(friction) || friction <= 0 || !Double.isFinite(speed) || speed < 0
                || !Double.isFinite(jump) || jump < 0 || !(bounce >= 0 && bounce <= 1) || climb == null)
            throw new IllegalArgumentException("Bad surface factors");
    }

    @FunctionalInterface
    public interface Sampler {
        Footing sample(Deck deck, double x, double y, double z, boolean supported);

        /** Zero unless the host has authorized flight for this player. */
        default double flyingSpeed() { return 0; }
        default boolean usingItem() { return false; }
    }

    /** Ground acceleration is reduced on a slippery surface while retained speed increases. */
    double acceleration() {
        return friction == .6 ? 1 : Math.min(8, .216 / (friction * friction * friction));
    }
}

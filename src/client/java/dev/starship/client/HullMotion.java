package dev.starship.client;

/** Cosmetic lights only. Rotation is local to the display, never the ship's deck or collision shape. */
enum HullMotion {
    ORRERY(8.17f, 1), PLASMA(-29.259f, -4);

    static final int PERIOD = 400;
    final float pivot;
    private final int turns;

    HullMotion(float pivot, int turns) {
        this.pivot = pivot;
        this.turns = turns;
    }

    static HullMotion forDeck(int deck, int flags) {
        if (flags != 2) return null;
        return switch (deck) {
            case 2 -> ORRERY;
            case 3 -> PLASMA;
            default -> null;
        };
    }

    float angle(float cycleTick) {
        return cycleTick * turns * (float) (Math.TAU / PERIOD);
    }
}

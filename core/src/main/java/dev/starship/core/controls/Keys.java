package dev.starship.core.controls;

/** Stable wire bits shared by keyboard mapping and server simulation. */
public final class Keys {
    public static final int FORWARD = 1;
    public static final int BACK = 2;
    public static final int LEFT = 4;
    public static final int RIGHT = 8;
    public static final int UP = 16;
    public static final int DOWN = 32;
    public static final int BRAKE = 64;
    public static final int MASK = FORWARD | BACK | LEFT | RIGHT | UP | DOWN | BRAKE;
    public static final int HEARTBEAT_TICKS = 4;
    public static final int TIMEOUT_TICKS = 10;

    public static int axis(int mask, int positive, int negative) {
        return ((mask & positive) == 0 ? 0 : 1) - ((mask & negative) == 0 ? 0 : 1);
    }

    private Keys() {}
}

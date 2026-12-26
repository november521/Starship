package dev.starship.cabin;

/** Stable G1 display states. The server owns the transition between modes. */
public enum NavMode {
    MANUAL, TURN, CRUISE, TERRAIN, VIEW, BRAKING, STOPPING, CLIMB, HIGH, ARRIVAL, REJOIN, CHARGE, PREPARE, ENTRY, EXIT, SYNC;

    public boolean jump() { return ordinal() >= CHARGE.ordinal(); }
    public boolean cruise() { return this != MANUAL && !jump(); }
    public boolean overflight() { return this == HIGH || this == ARRIVAL || this == REJOIN; }
    public boolean canStop() { return this != MANUAL && this != ARRIVAL && this != REJOIN && this != EXIT && this != SYNC; }
    public boolean stream() { return this == ENTRY || this == EXIT || this == SYNC; }

    private static final NavMode[] LIST = values();
    public static NavMode of(int id) {
        return id >= 0 && id < LIST.length ? LIST[id] : MANUAL;
    }
}

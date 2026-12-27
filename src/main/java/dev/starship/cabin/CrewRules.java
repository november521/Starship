package dev.starship.cabin;

/** Shared by boarding, deck exits and local mining effects. The wire limit is versioned separately. */
final class CrewRules {
    static final int MAX_MEMBERS = 8;

    private CrewRules() {}

    static boolean full(int aboard) { return aboard >= MAX_MEMBERS; }
}

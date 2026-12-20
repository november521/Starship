package dev.starship.cabin;

import dev.starship.space.cabin.SpaceSize;

/** Stable save and network IDs. Only reviewed sizes can reserve backing columns. */
public enum CabinPlan {
    TRIAL(0, SpaceSize.CABIN),
    HANGAR(1, SpaceSize.HANGAR);

    public final int id;
    public final SpaceSize size;
    final double reachSquared;
    final dev.starship.core.geometry.Box hull;

    CabinPlan(int id, SpaceSize size) {
        this.id = id;
        this.size = size;
        this.hull = size.hull();
        reachSquared = Math.max(100, size.radiusSquared(2));
    }

    static CabinPlan byId(int id) {
        return switch (id) {
            case 0 -> TRIAL;
            case 1 -> HANGAR;
            default -> null;
        };
    }
}

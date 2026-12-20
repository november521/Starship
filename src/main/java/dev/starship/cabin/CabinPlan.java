package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.space.cabin.Gangway;
import dev.starship.space.cabin.SpaceSize;

/** Stable save and network IDs. Only reviewed sizes can reserve backing columns. */
public enum CabinPlan {
    TRIAL(0, SpaceSize.CABIN, false),
    HANGAR(1, SpaceSize.HANGAR, false),
    DOCK(2, SpaceSize.CABIN, true),
    OPEN_HANGAR(3, SpaceSize.HANGAR, true);

    public final int id;
    public final SpaceSize size;
    public final Gangway opening;
    final double reachSquared;
    final dev.starship.core.geometry.Box hull;

    CabinPlan(int id, SpaceSize size, boolean open) {
        this.id = id;
        this.size = size;
        this.hull = size.hull();
        this.opening = open ? new Gangway(size) : null;
        reachSquared = Math.max(100, size.radiusSquared(2));
    }

    boolean atHelm(Cell cell) {
        return opening != null && cell.x() == 0 && cell.y() == 1 && cell.z() == size.maxZ() + 1;
    }

    static CabinPlan byId(int id) {
        return switch (id) {
            case 0 -> TRIAL;
            case 1 -> HANGAR;
            case 2 -> DOCK;
            case 3 -> OPEN_HANGAR;
            default -> null;
        };
    }
}

package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.space.cabin.Gangway;
import dev.starship.space.cabin.SpaceSize;

/** Stable save and network IDs. Only reviewed sizes can reserve backing columns. */
public enum CabinPlan {
    TRIAL(0, SpaceSize.CABIN, false),
    HANGAR(1, SpaceSize.HANGAR, false),
    DOCK(2, SpaceSize.CABIN, true),
    OPEN_HANGAR(3, SpaceSize.HANGAR, true),
    GUNGNIR(4, GungnirDeck.SIZE, null, GungnirDeck.ENVELOPE),
    DAYLIGHT(5, DaylightDeck.SIZE, null, DaylightDeck.ENVELOPE);

    static final SpaceSize WIRE = new SpaceSize(69, 64, 22);

    public boolean starship() { return this == GUNGNIR || this == DAYLIGHT; }

    /** Same real silhouette for rain shielding and distant terrain lighting. */
    public dev.starship.space.cabin.RoofProfile roof() {
        return switch (this) {
            case GUNGNIR -> GungnirSkin.ROOF;
            case DAYLIGHT -> DaylightSkin.ROOF;
            default -> throw new IllegalStateException("No G1 hull");
        };
    }

    boolean exterior() { return opening != null || starship(); }

    public BridgeChair chair(dev.starship.space.cabin.Deck.Hit hit) {
        return switch (this) {
            case DAYLIGHT -> DaylightDeck.chair(hit);
            case GUNGNIR -> GungnirDeck.chair(hit);
            default -> null;
        };
    }

    public final int id;
    public final SpaceSize size;
    public final Gangway opening;
    final double reachSquared;
    final dev.starship.core.geometry.Box hull;

    CabinPlan(int id, SpaceSize size, boolean open) {
        this(id, size, open ? new Gangway(size) : null, size.hull());
    }

    CabinPlan(int id, SpaceSize size, Gangway opening, dev.starship.core.geometry.Box hull) {
        this.id = id;
        this.size = size;
        this.hull = hull;
        this.opening = opening;
        reachSquared = Math.max(100, size.radiusSquared(2));
    }

    public boolean editable(int x, int y, int z) {
        return switch (this) {
            case GUNGNIR -> GungnirDeck.buildable(x, y, z);
            case DAYLIGHT -> DaylightDeck.buildable(x, y, z);
            default -> size.contains(x, y, z);
        };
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
            case 4 -> GUNGNIR;
            case 5 -> DAYLIGHT;
            default -> null;
        };
    }
}

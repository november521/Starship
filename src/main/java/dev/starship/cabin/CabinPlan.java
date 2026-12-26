package dev.starship.cabin;

import dev.starship.core.design.DaylightSpec;
import dev.starship.core.design.GungnirSpec;
import dev.starship.core.design.ShipSpec;
import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.space.cabin.Deck;
import dev.starship.space.cabin.Gangway;
import dev.starship.space.cabin.SpaceSize;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Stable save and network IDs. Only reviewed sizes can reserve backing columns. */
public enum CabinPlan {
    TRIAL(0, SpaceSize.CABIN, false),
    HANGAR(1, SpaceSize.HANGAR, false),
    DOCK(2, SpaceSize.CABIN, true),
    OPEN_HANGAR(3, SpaceSize.HANGAR, true),
    GUNGNIR(4, GungnirDeck.SIZE, null, GungnirDeck.ENVELOPE, GungnirSpec.INSTANCE, GungnirHelm.BOW),
    DAYLIGHT(5, DaylightDeck.SIZE, null, DaylightDeck.ENVELOPE, DaylightSpec.INSTANCE, 0);

    static final SpaceSize WIRE = new SpaceSize(69, 64, 22);

    public boolean starship() { return this == GUNGNIR || this == DAYLIGHT; }

    /** Flight, navigation and the client chart use the same design and local yaw. */
    public ShipSpec spec() {
        if (spec == null) throw new IllegalStateException("No G1 hull");
        return spec;
    }

    void install(Deck deck) {
        switch (this) {
            case GUNGNIR -> GungnirDeck.install(deck);
            case DAYLIGHT -> DaylightDeck.install(deck);
            default -> { }
        }
    }

    void ceilingLights(Consumer<Cell> place) {
        switch (this) {
            case GUNGNIR -> GungnirDeck.ceilingLights(place);
            case DAYLIGHT -> DaylightDeck.ceilingLights(place);
            default -> { }
        }
    }

    void barriers(Consumer<Cell> place) {
        switch (this) {
            case GUNGNIR -> GungnirDeck.forEachBarrier(place);
            case DAYLIGHT -> DaylightDeck.barriers(place);
            default -> { }
        }
    }

    /** Strict membership at an already sampled position. Rejoining an old save can snap to a floor. */
    boolean admitsContact(Point at, boolean hatchOpen) {
        return switch (this) {
            case GUNGNIR -> GungnirDeck.inside(at);
            case DAYLIGHT -> DaylightDeck.contact(at, hatchOpen) != null;
            default -> true; // The test cabins use the caller's existing bounds and gangway checks.
        };
    }

    Point bridgeExit(Point aisle, Predicate<Point> free) {
        return switch (this) {
            case GUNGNIR -> GungnirDeck.bridgeExit(aisle, free);
            case DAYLIGHT -> DaylightDeck.bridgeExit(aisle, free);
            default -> throw new IllegalStateException("No G1 bridge");
        };
    }

    /** Same real silhouette for rain shielding and distant terrain lighting. */
    public dev.starship.space.cabin.RoofProfile roof() {
        return switch (this) {
            case GUNGNIR -> GungnirSkin.ROOF;
            case DAYLIGHT -> DaylightSkin.ROOF;
            default -> throw new IllegalStateException("No G1 hull");
        };
    }

    boolean exterior() { return opening != null || starship(); }

    public BridgeChair chair(Deck.Hit hit) {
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
    final Box hull;
    private final ShipSpec spec;
    final float bowOffset;

    CabinPlan(int id, SpaceSize size, boolean open) {
        this(id, size, open ? new Gangway(size) : null, size.hull(), null, 0);
    }

    CabinPlan(int id, SpaceSize size, Gangway opening, Box hull, ShipSpec spec, float bowOffset) {
        this.id = id;
        this.size = size;
        this.hull = hull;
        this.spec = spec;
        this.bowOffset = bowOffset;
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

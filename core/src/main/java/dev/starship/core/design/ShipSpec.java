package dev.starship.core.design;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Ordered from the command deck down. Coordinates in saves are relative to the original deck. */
public record ShipSpec(Box hull, FlightLimits limits, List<DeckPlan> decks, int capacity, Set<String> palette) {
    public ShipSpec(Box hull, FlightLimits limits, DeckPlan deck, int capacity, Set<String> palette) {
        this(hull, limits, List.of(deck), capacity, palette);
    }

    public ShipSpec {
        Objects.requireNonNull(limits);
        decks = List.copyOf(decks);
        palette = Set.copyOf(palette);
        if (capacity < 1 || capacity > 64 || decks.isEmpty()) {
            throw new IllegalArgumentException("Invalid ship capacity or no deck");
        }
        double origin = decks.getFirst().floor();
        double above = Double.POSITIVE_INFINITY;
        for (DeckPlan deck : decks) {
            double difference = deck.floor() - origin;
            if (deck.walkingArea().maxY() > above || Math.rint(difference) != difference
                    || !hull.contains(deck.walkingArea()) || !hull.contains(deck.floorSlab())
                    || !deck.furniture().stream().allMatch(hull::contains)
                    || !hull.contains(DeckPlan.playerBox(deck.helm()))) {
                throw new IllegalArgumentException("Misaligned, overlapping or out-of-hull deck");
            }
            above = deck.floorSlab().minY();
        }
    }

    public DeckPlan deck() { return decks.getFirst(); }

    /** Return the zero-based level or -1 in a service void or outside the pressure hull. */
    public int levelAt(double height) {
        for (int i = 0; i < decks.size(); i++) {
            DeckPlan floor = decks.get(i);
            if (height >= floor.floor() && height < floor.walkingArea().maxY()) return i;
        }
        return -1;
    }

    public boolean accepts(Cell cell) {
        double origin = deck().floor();
        int level = levelAt(origin + cell.y());
        return level >= 0 && decks.get(level).accepts(cell.bounds(origin));
    }

    public boolean onLift(Point feet) {
        if (decks.size() == 1) return false;
        int i = levelAt(feet.y());
        if (i < 0) return false;
        Point pad = decks.get(i).entry();
        return Math.abs(feet.y() - pad.y()) < .001 && Math.abs(feet.x() - pad.x()) <= .77
                && Math.abs(feet.z() - pad.z()) <= .77;
    }
}

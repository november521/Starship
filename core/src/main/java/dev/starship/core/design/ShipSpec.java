package dev.starship.core.design;

import dev.starship.core.geometry.Box;
import java.util.Objects;
import java.util.Set;

/** Immutable per-type settings. Live instances never share mutable simulation state. */
public record ShipSpec(Box hull, FlightLimits limits, DeckPlan deck, int capacity, Set<String> palette) {
    public ShipSpec {
        Objects.requireNonNull(limits);
        palette = Set.copyOf(palette);
        if (capacity < 1 || capacity > 64 || !hull.contains(deck.walkingArea()) || !hull.contains(deck.floorSlab())
                || !deck.furniture().stream().allMatch(hull::contains)
                || !hull.contains(DeckPlan.playerBox(deck.helm()))) {
            throw new IllegalArgumentException("Invalid capacity or deck outside hull");
        }
    }
}

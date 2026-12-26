package dev.starship.cabin;

import dev.starship.core.design.DaylightSpec;
import dev.starship.core.design.GungnirSpec;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import java.util.HashSet;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CabinPlanTest {
    @Test void helmAndChartShareTheDesignAndLocalHeading() {
        assertSame(GungnirSpec.INSTANCE, CabinPlan.GUNGNIR.spec());
        assertSame(DaylightSpec.INSTANCE, CabinPlan.DAYLIGHT.spec());
        assertEquals(90, CabinPlan.GUNGNIR.bowOffset);
        assertEquals(0, CabinPlan.DAYLIGHT.bowOffset);
        for (var plan : CabinPlan.values()) {
            if (plan.starship()) continue;
            assertThrows(IllegalStateException.class, plan::spec);
            assertEquals(0, plan.bowOffset);
            plan.barriers(c -> fail("unexpected bulkhead in " + plan));
        }
    }

    @Test void deckAndBackingColumnsAgreeOnTheirImmutableCells() {
        for (var plan : new CabinPlan[]{CabinPlan.DAYLIGHT, CabinPlan.GUNGNIR}) {
            var barriers = new HashSet<Cell>();
            plan.barriers(barriers::add);
            assertFalse(barriers.isEmpty());
            var deck = new dev.starship.space.cabin.Deck(plan.size, plan.opening);
            plan.install(deck);
            for (var cell : barriers) {
                assertTrue(plan.size.contains(cell), cell::toString);
                assertFalse(deck.shape(cell).solid().isEmpty(), cell::toString);
            }
        }
    }

    @Test void gungnirLandingToleranceDoesNotPullOutsideEntitiesThroughTheDeck() {
        var ship = CabinPlan.GUNGNIR;
        var feet = new Point(2, 7, 0);
        var below = new Point(2, 6.95, 0);
        assertTrue(ship.admitsContact(feet, false));
        assertFalse(ship.admitsContact(below, false));
        assertNotNull(GungnirDeck.contact(below));
    }
}

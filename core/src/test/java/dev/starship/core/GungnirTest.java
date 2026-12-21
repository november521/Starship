package dev.starship.core;

import dev.starship.core.design.DeckPlan;
import dev.starship.core.design.GungnirSpec;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Pose;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GungnirTest {
    @Test void theHelmAndAisleStayClearOfAllTwentyFourBuildingCells() {
        var plan = GungnirSpec.INSTANCE.deck();
        assertEquals(8.5, plan.floor());
        assertTrue(plan.walkingArea().contains(DeckPlan.playerBox(plan.entry())));
        assertTrue(plan.walkingArea().contains(DeckPlan.playerBox(plan.helm())));
        for (int x = -4; x <= 4; x++) {
            for (int z = -18; z <= -10; z++) {
                for (int y = -1; y <= 3; y++) {
                    boolean expected = Math.abs(x) >= 1 && Math.abs(x) <= 2
                            && z >= -16 && z < -13 && y >= 0 && y <= 1;
                    assertEquals(expected, plan.accepts(new Cell(x,y,z)));
                }
            }
        }
    }

    @Test void broadsideAndDiagonalPosesFitTheNeighbourSearch() {
        var hull = GungnirSpec.INSTANCE.hull();
        for (int angle = 0; angle < 360; angle++) {
            var bounds = hull.transformed(new Pose(0, 0, 0, angle));
            assertTrue(Math.max(-bounds.minX(), bounds.maxX()) + 2 < 64);
            assertTrue(Math.max(-bounds.minZ(), bounds.maxZ()) + 2 < 64);
        }
    }
}

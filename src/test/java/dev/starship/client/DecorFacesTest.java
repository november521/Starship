package dev.starship.client;

import dev.starship.core.geometry.Cell;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DecorFacesTest {
    private static final Cell CENTRE = new Cell(2, -11, -6);

    @Test void onlyAFullyObstructedViewCanDisappear() {
        var wall = new HashSet<>(Set.of(new Cell(1, -11, -6), new Cell(2, -10, -6)));
        int sides = DecorFaces.neighbours(CENTRE, wall::contains);
        assertFalse(DecorFaces.visible(sides, -4, 3, .1));
        assertTrue(DecorFaces.visible(sides, -4, 3, -.51));
        assertTrue(DecorFaces.visible(sides, -4, 3, .51));
        assertTrue(DecorFaces.visible(sides, -4, -2, 0));
        assertTrue(DecorFaces.visible(sides, 4, 3, 0));
        assertTrue(DecorFaces.visible(sides, -1, .1, 0));
        wall.remove(new Cell(2, -10, -6));
        assertTrue(DecorFaces.visible(DecorFaces.neighbours(CENTRE, wall::contains), -4, 3, .1));
    }

    @Test void eachNeighbourShieldsOnlyItsOwnFace() {
        for (int axis = 0; axis < 3; axis++) {
            for (int sign : new int[]{-1, 1}) {
                int x = axis == 0 ? sign : 0;
                int y = axis == 1 ? sign : 0;
                int z = axis == 2 ? sign : 0;
                var next = new Cell(CENTRE.x() + x, CENTRE.y() + y, CENTRE.z() + z);
                int shield = DecorFaces.neighbours(CENTRE, next::equals);
                assertFalse(DecorFaces.visible(shield, 4*x, 4*y, 4*z));
                assertTrue(DecorFaces.visible(shield, -4*x, -4*y, -4*z));
                assertTrue(DecorFaces.visible(0, 4*x, 4*y, 4*z));
            }
        }
    }
}

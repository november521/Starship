package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.space.cabin.SpaceSize;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CabinPresetLightTest {
    @Test void emptyDaylightHasItsCeilingBeforeTheFirstEdit() {
        var room = new CabinSurface(DaylightDeck.SIZE);
        assertEquals(15, room.lightAt(new Cell(2, 2, -2)));
        assertEquals(14, room.lightAt(new Cell(2, 1, -2)));
        assertEquals(13, room.lightAt(new Cell(0, 1, -2)));
        assertNull(room.lighting(), "unmodified ships need no private light field");
    }

    @Test void continuousProbesUseTheCentredXAndTheLowerZBoundary() {
        var room = new CabinSurface(DaylightDeck.SIZE);
        assertEquals(15, room.probeLight(-2.5, 2.25, -2));
        assertEquals(14, room.probeLight(-2.501, 2.25, -2));
        assertEquals(14, room.probeLight(-2, 2.25, -2.001));
        assertEquals(14, room.probeLight(1.5, 1.27, -1.001));
        assertEquals(13, room.probeLight(1.499, 1.27, -1.001));
    }

    @Test void probesOutsideTheShipRequestWorldLight() {
        var room = new CabinSurface(DaylightDeck.SIZE);
        assertEquals(-1, room.probeLight(0, -.001, 0));
        assertEquals(-1, room.probeLight(0, DaylightDeck.SIZE.height(), 0));
        assertEquals(-1, room.probeLight(DaylightDeck.SIZE.halfWidth(), 1, 0));
        assertEquals(-1, room.probeLight(0, 1, DaylightDeck.SIZE.halfLength()));
    }

    @Test void emptyGungnirHasAllFixtureRowsAndNoPrivatePages() {
        var room = new CabinSurface(GungnirDeck.SIZE);
        GungnirDeck.ceilingLights(c -> {
            assertEquals(15, room.lightAt(c));
            assertTrue(room.lightAt(new Cell(c.x(), c.y() - 1, c.z())) >= 14);
        });
        assertEquals(13, room.lightAt(new Cell(0, 8, -1)));
        assertEquals(15, room.lightAt(new Cell(9, 21, -3)));
        assertEquals(14, room.lightAt(new Cell(9, 20, -3)));
        assertNull(room.lighting());
    }

    @Test void noCeilingLightsAddedToTestRooms() {
        var room = new CabinSurface(SpaceSize.HANGAR);
        assertEquals(8, room.lightAt(new Cell(2, 1, -2)));
        assertNull(room.lighting());
    }
}

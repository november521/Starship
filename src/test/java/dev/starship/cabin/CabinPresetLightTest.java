package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CabinPresetLightTest {
    @Test void emptyDaylightHasItsCeilingBeforeTheFirstEdit() {
        var room = new CabinSurface(CabinPlan.DAYLIGHT);
        assertEquals(15, room.lightAt(new Cell(2, 2, -2)));
        assertEquals(14, room.lightAt(new Cell(2, 1, -2)));
        assertEquals(13, room.lightAt(new Cell(0, 1, -2)));
        assertNull(room.lighting(), "unmodified ships need no private light field");
    }

    @Test void continuousProbesUseTheCentredXAndTheLowerZBoundary() {
        var room = new CabinSurface(CabinPlan.DAYLIGHT);
        assertEquals(15, room.probeLight(-2.5, 2.25, -2));
        assertEquals(14, room.probeLight(-2.501, 2.25, -2));
        assertEquals(14, room.probeLight(-2, 2.25, -2.001));
        assertEquals(14, room.probeLight(1.5, 1.27, -1.001));
        assertEquals(13, room.probeLight(1.499, 1.27, -1.001));
    }

    @Test void probesOutsideTheShipRequestWorldLight() {
        var room = new CabinSurface(CabinPlan.DAYLIGHT);
        assertEquals(-1, room.probeLight(0, -.001, 0));
        assertEquals(-1, room.probeLight(0, DaylightDeck.SIZE.height(), 0));
        assertEquals(-1, room.probeLight(DaylightDeck.SIZE.halfWidth(), 1, 0));
        assertEquals(-1, room.probeLight(0, 1, DaylightDeck.SIZE.halfLength()));
    }

    @Test void emptyGungnirHasAllFixtureRowsAndNoPrivatePages() {
        var room = new CabinSurface(CabinPlan.GUNGNIR);
        GungnirDeck.ceilingLights(c -> {
            assertEquals(15, room.lightAt(c));
            assertTrue(room.lightAt(new Cell(c.x(), c.y() - 1, c.z())) >= 14);
        });
        assertEquals(13, room.lightAt(new Cell(0, 8, -1)));
        assertEquals(15, room.lightAt(new Cell(9, 21, -3)));
        assertEquals(14, room.lightAt(new Cell(9, 20, -3)));
        assertNull(room.lighting());
    }

    @Test void equalBoundsDoNotImplyTheSameFixtures() {
        var point = new Cell(2, 2, -2);
        var other = new Cell(-2, 2, 9);
        var real = new CabinSurface(CabinPlan.DAYLIGHT);
        var alternate = new CabinSurface(new CabinLighting(DaylightDeck.SIZE, 9, List.of(other)));
        assertEquals(15, real.lightAt(point));
        assertEquals(9, alternate.lightAt(point));
        assertEquals(15, alternate.lightAt(other));
        assertEquals(14, real.lightAt(other));
    }

    @Test void editsNeverMutateAnotherHullOrTheSharedEmptyField() {
        var preset = CabinLighting.of(CabinPlan.DAYLIGHT);
        assertSame(preset, CabinLighting.of(CabinPlan.DAYLIGHT));
        var a = preset.newField();
        var b = preset.newField();
        var lamp = new Cell(2, 2, -2);
        a.set(lamp, true, 0);
        a.settle(index -> {});
        b.settle(index -> {});
        assertTrue(a.opaque(2, 2, -2));
        assertFalse(b.opaque(2, 2, -2));
        assertEquals(15, b.get(2, 2, -2));
        assertEquals(15, new CabinSurface(CabinPlan.DAYLIGHT).lightAt(lamp));
    }

    @Test void noCeilingLightsAddedToTestRooms() {
        for (var plan : CabinPlan.values()) assertEquals(plan.size, CabinLighting.of(plan).size);
        assertEquals(13, new CabinSurface(CabinPlan.TRIAL).ambient());
        assertEquals(13, new CabinSurface(CabinPlan.DOCK).ambient());
        assertEquals(8, new CabinSurface(CabinPlan.OPEN_HANGAR).ambient());
        var room = new CabinSurface(CabinPlan.HANGAR);
        assertEquals(8, room.lightAt(new Cell(2, 1, -2)));
        assertNull(room.lighting());
    }
}

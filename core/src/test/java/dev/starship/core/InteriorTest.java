package dev.starship.core;

import dev.starship.core.controls.Keys;
import dev.starship.core.design.DaylightSpec;
import dev.starship.core.design.DeckPlan;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.interior.Interior;
import dev.starship.core.interior.Walker;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class InteriorTest {
    private static final DeckPlan PLAN = DaylightSpec.INSTANCE.deck();
    private static final Cell SHELF = new Cell(1, 0, -10);
    private final Interior room = new Interior(DaylightSpec.INSTANCE);

    @Test void walkFromEntryToCockpitAndWall() {
        Walker rider = new Walker(PLAN.entry());
        for (int i = 0; i < 200; i++) rider = rider.step(Keys.FORWARD, 0, PLAN.floor(), room);
        assertTrue(rider.feet().z() > 10.55 && rider.feet().z() <= 10.75);
        for (int i = 0; i < 60; i++) rider = rider.step(Keys.LEFT, 0, PLAN.floor(), room);
        assertTrue(rider.feet().x() > 3.0 && rider.feet().x() <= 3.2);
        assertFalse(room.clear(new Point(3, PLAN.floor(), 8.5)));
    }

    @Test void heldJumpDoesNotBunnyHopOrHitRoof() {
        Walker rider = new Walker(PLAN.entry());
        double peak = 0;
        for (int i = 0; i < 50; i++) {
            rider = rider.step(Keys.UP, 0, PLAN.floor(), room);
            peak = Math.max(peak, rider.feet().y() - PLAN.floor());
        }
        assertTrue(peak > 0.8 && peak < 1.15);
        assertEquals(PLAN.entry(), rider.feet());
    }

    @Test void aisleAndFixturesAreNotEditable() {
        assertTrue(PLAN.accepts(SHELF));
        assertFalse(PLAN.accepts(new Cell(0, 1, -9)));
        assertTrue(PLAN.accepts(new Cell(2, 0, 5)));
        assertFalse(PLAN.accepts(new Cell(3, 0, 8)));
        assertFalse(PLAN.accepts(new Cell(1, 0, -11)));
        assertFalse(PLAN.accepts(new Cell(1, 3, -10)));
        assertFalse(PLAN.accepts(new Cell(Integer.MAX_VALUE, 0, 0)));
    }

    @Test void everyDeckTileHasAnUnambiguousFootprint() {
        int walkable = 0;
        int editable = 0;
        for (int x = -4; x <= 4; x++) {
            for (int z = -14; z <= 11; z++) {
                boolean inside = Math.abs(x) <= 3 && z >= -13 && z < 11;
                boolean booth = Math.abs(x) == 3 && Math.abs(Math.abs(z) - 8) <= 1;
                boolean clear = room.clear(new Point(x, 0, z + .5));
                assertEquals(inside && !booth, clear, "feet " + x + "," + z);
                if (clear) walkable++;
                for (int y = -1; y <= 3; y++) {
                    Cell cell = new Cell(x, y, z);
                    boolean build = inside && z >= -10 && z < 10 && x != 0 && y >= 0 && y < 3;
                    assertEquals(build && !(booth && y < 2), PLAN.accepts(cell), cell.toString());
                    if (PLAN.accepts(cell)) editable++;
                }
            }
        }
        assertEquals(156, walkable);
        assertEquals(336, editable);
        assertEquals(0, PLAN.floor());
        assertEquals(3, PLAN.walkingArea().maxY());
    }

    @Test void allPreviouslyBuildableColumnsAreStillAvailable() {
        var legacy = new java.util.HashMap<Cell, String>();
        for (int x : new int[]{-2, -1, 1, 2}) {
            for (int z = -10; z < 10; z++) {
                for (int y = 0; y < 3; y++) legacy.put(new Cell(x, y, z), "minecraft:stone");
            }
        }
        room.restore(legacy);
        assertEquals(240, room.snapshot().size());
        for (int z = -13; z < 11; z++) assertTrue(room.clear(new Point(0, 0, z + .5)));
    }

    @Test void collisionAccountsForHalfOffsetAndNegativeCoordinates() {
        room.restore(Map.of(SHELF, "minecraft:bookshelf"));
        assertFalse(room.clear(new Point(0.21, PLAN.floor(), -9.6)));
        assertTrue(room.clear(new Point(0.19, PLAN.floor(), -9.6)));
        assertTrue(room.clear(new Point(1, PLAN.floor(), -8.69)));
        assertFalse(room.clear(new Point(1, PLAN.floor(), -8.71)));
    }

    @Test void lowOverheadBlocksJumpButNotWalking() {
        room.restore(Map.of(new Cell(1, 2, -10), "minecraft:stone"));
        Walker rider = new Walker(new Point(1, PLAN.floor(), -9.5));
        assertTrue(room.clear(rider.feet()));
        assertEquals(rider.feet(), rider.step(Keys.UP, 0, PLAN.floor(), room).feet());
    }

    @Test void atomicRestoreAndImmutableViews() {
        room.restore(Map.of(SHELF, "minecraft:bookshelf"));
        var snapshot = room.snapshot();
        assertThrows(UnsupportedOperationException.class, snapshot::clear);
        assertThrows(IllegalArgumentException.class, () -> room.restore(Map.of(SHELF, "minecraft:tnt")));
        assertSame(snapshot, room.snapshot());
        assertEquals(Interior.Result.APPLIED, room.remove(SHELF));
        assertEquals(1, snapshot.size());
        assertTrue(room.snapshot().isEmpty());
    }

    @Test void rejectedEditsDoNotTouchSnapshot() {
        var before = room.snapshot();
        assertEquals(Interior.Result.BLOCKED, room.place(SHELF, "minecraft:stone", b -> true));
        assertEquals(Interior.Result.UNSUPPORTED, room.place(SHELF, "minecraft:barrel", b -> false));
        assertEquals(Interior.Result.UNCHANGED, room.remove(SHELF));
        assertSame(before, room.snapshot());
    }
}

package dev.starship.core;

import dev.starship.core.controls.Keys;
import dev.starship.core.design.DaylightSpec;
import dev.starship.core.design.GungnirSpec;
import dev.starship.core.design.ShipSpec;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.core.interior.Interior;
import dev.starship.core.simulation.ShipSimulation;
import dev.starship.core.simulation.ShipSimulation.Role;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class DeckTravelTest {
    private static final ShipSpec SHIP = GungnirSpec.INSTANCE;
    private static final Pose POSE = new Pose(100, 90, 320, 61);
    private final ShipSimulation sim = new ShipSimulation(SHIP);

    private Point tick(int keys, int ticks) {
        for (int i = 0; i < ticks; i++) {
            sim.input(2, keys);
            sim.tickCabin(POSE, id -> POSE.yaw());
        }
        return position(2);
    }

    private Point position(int id) {
        var points = new HashMap<Integer, Point>();
        sim.visitCrew(points::put);
        return points.get(id);
    }

    @Test void singleStepTravelNeverMovesThePilotOrPassesAnIntermediateDeck() {
        sim.board(1, Role.PILOT);
        sim.board(2, Role.PASSENGER);
        var helm = position(1);
        for (int i : new int[]{1, 2, 3, 3, 2, 1, 0}) {
            double height = position(2).y();
            int keys = i == 3 || SHIP.decks().get(i).floor() < height ? Keys.DOWN : Keys.UP;
            assertEquals(SHIP.decks().get(i).entry(), tick(keys, 27));
            tick(0, 2);
            assertEquals(helm, position(1));
            assertEquals(1, sim.pilot());
        }
        assertTrue(tick(Keys.UP, 1).y() > helm.y());
        assertEquals(SHIP.deck().entry(), tick(0, 24));
    }

    @Test void transferIsPadOnlyAndCannotCreateACrossDeckEdit() {
        sim.board(2, Role.PASSENGER);
        tick(Keys.DOWN, 1);
        tick(0, 1);
        var feet = tick(Keys.BACK, 31);
        assertFalse(SHIP.onLift(feet));
        assertEquals(feet, tick(Keys.DOWN, 20));
        assertEquals(1.5, tick(0, 1).y());
        assertEquals(Interior.Result.UNCHANGED, sim.place(2, "minecraft:stone",
                p -> Optional.of(new Cell(2, 0, -14))));
        tick(0, 4);
        assertEquals(Interior.Result.APPLIED, sim.place(2, "minecraft:stone",
                p -> Optional.of(new Cell(2, -7, -23))));
        assertTrue(tick(Keys.UP, 1).y() > feet.y());
        assertEquals(feet, tick(0, 22));
        tick(Keys.FORWARD, 31);
        assertEquals(SHIP.deck().entry(), tick(Keys.UP, 1));
        assertEquals(Interior.Result.UNCHANGED, sim.remove(2, p -> Optional.of(new Cell(2, -7, -23))));
        assertEquals(1, sim.blocks().size());
    }

    @Test void allEditableColumnsStayOutsideFixturesAndLeaveTheEntireAisleOpen() {
        var cells = new HashMap<Cell, String>();
        var counts = new int[4];
        for (int x = -5; x <= 5; x++) {
            for (int y = -22; y <= 4; y++) {
                for (int z = -38; z <= 15; z++) {
                    var c = new Cell(x, y, z);
                    if (!SHIP.accepts(c)) continue;
                    assertNotEquals(0, x);
                    cells.put(c, "minecraft:bookshelf");
                    counts[SHIP.levelAt(y + 8.5)]++;
                }
            }
        }
        assertArrayEquals(new int[]{24, 198, 180, 8}, counts);
        var room = new Interior(SHIP);
        room.restore(cells);
        for (var d : SHIP.decks()) {
            assertTrue(room.clear(d.entry()));
            for (double z = d.aisle().minZ() + .31; z < d.aisle().maxZ() - .3; z += .1) {
                assertTrue(room.clear(new Point(0, d.floor(), z)));
                assertFalse(room.clear(new Point(1, d.floor(), z)));
            }
        }
        assertFalse(SHIP.accepts(new Cell(1, -18, -28)));
        assertFalse(SHIP.accepts(new Cell(0, -7, -23)));
        assertFalse(SHIP.accepts(new Cell(2, Integer.MAX_VALUE, -14)));
        assertFalse(room.clear(new Point(0, 0, -15)));
    }

    @Test void walkToEveryRoomAndAroundObstaclesWithPlayerClearance() {
        var room = new Interior(SHIP);
        // Follow the aisle from each landing. Divert around the central equipment.
        for (int sign : List.of(-1, 1)) {
            walk(room, 1.5, 0, -16.3, 0, 5.7, sign * 2.19, 5.7, sign * 2.19, 10.71, 0, 10.71);
            walk(room, 1.5, 0, -16.3, 0, -31.2, 2, -31.2);
            // Turn before the BAY A railings and cross behind the platform.
            walk(room, -3.5, 0, -16.3, 0, -.15, sign * 3.61, -.15, sign * 3.61, 12.77, 0, 12.77);
            assertFalse(room.clear(new Point(sign * 3.075, -3.5, 1.41)));
            walk(room, -3.5, 0, -16.3, 0, -25.68, sign * 2.51, -25.68, sign * 2.51, -32.9, 0, -32.9);
            walk(room, -10.5, 0, -16.3, 0, -25.52, sign * 1.9, -25.52);
        }
        walk(room, -3.5, 0, -16.3, 0, 1.56);
        assertEquals(44, SHIP.decks().get(2).furniture().size());
        assertFalse(room.clear(new Point(0, 1.5, 8.17)));
        assertFalse(room.clear(new Point(0, -3.5, -29.259)));
        assertFalse(room.clear(new Point(0, -3.5, 6)));
        assertFalse(room.clear(new Point(2.5, 1.5, -7.4)));
        assertTrue(room.clear(new Point(0, -10.5, -22)));
    }

    private static void walk(Interior room, double floor, double... path) {
        for (int i = 2; i < path.length; i += 2) {
            double x = path[i - 2], z = path[i - 1];
            double dx = path[i] - x, dz = path[i + 1] - z;
            int steps = 1 + (int) (Math.hypot(dx, dz) * 10);
            for (int j = 0; j <= steps; j++) {
                var p = new Point(x + dx * j / steps, floor, z + dz * j / steps);
                assertTrue(room.clear(p), () -> "Blocked at " + p);
            }
        }
    }

    @Test void preventAmbiguousOrInvalidDeckDrawings() {
        assertThrows(UnsupportedOperationException.class, () -> SHIP.decks().clear());
        assertThrows(IllegalArgumentException.class, () -> new ShipSpec(SHIP.hull(), SHIP.limits(),
                List.of(SHIP.deck(), SHIP.deck()), 8, SHIP.palette()));
        assertThrows(IllegalArgumentException.class, () -> new ShipSpec(SHIP.hull(), SHIP.limits(),
                List.of(), 8, SHIP.palette()));
        assertFalse(DaylightSpec.INSTANCE.onLift(DaylightSpec.INSTANCE.deck().entry()));
    }
}

package dev.starship.core;

import dev.starship.core.controls.Keys;
import dev.starship.core.design.DaylightSpec;
import dev.starship.core.design.FlightLimits;
import dev.starship.core.design.ShipSpec;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Pose;
import dev.starship.core.interior.Interior;
import dev.starship.core.simulation.ShipSimulation;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static dev.starship.core.simulation.ShipSimulation.Role.PASSENGER;
import static dev.starship.core.simulation.ShipSimulation.Role.PILOT;
import static org.junit.jupiter.api.Assertions.*;

class ShipIsolationTest {
    private static final ShipSpec SPEC = DaylightSpec.INSTANCE;
    private static final Pose ORIGIN = new Pose(0, 90, 0, 0);
    private static final Cell SHELF = new Cell(1, 0, -10);

    @Test void sharedSpecificationNeverSharesSessionsOrDecorations() {
        var one = new ShipSimulation(SPEC);
        var two = new ShipSimulation(SPEC);
        assertTrue(one.board(1, PILOT));
        assertTrue(one.board(2, PASSENGER));
        assertTrue(two.board(3, PILOT));
        assertEquals(Interior.Result.APPLIED, one.place(2, "minecraft:bookshelf", p -> Optional.of(SHELF)));
        one.input(1, Keys.FORWARD);
        assertNotEquals(ORIGIN, one.tick(ORIGIN, id -> 0, pose -> true).pose());
        assertEquals(ORIGIN, two.tick(ORIGIN, id -> 0, pose -> fail("idle ship")).pose());
        assertTrue(two.blocks().isEmpty());
        two.restore(Map.of());
        assertEquals(1, one.pilot());
        assertEquals(Map.of(SHELF, "minecraft:bookshelf"), one.blocks());
    }

    @Test void aDifferentEngineAndCapacityOnlyRequireAnotherSpecification() {
        var materials = new HashSet<>(Set.of("minecraft:stone"));
        var slow = new ShipSpec(SPEC.hull(), new FlightLimits(2, 1, 2, 8, 20, 8, 16), SPEC.deck(), 1, materials);
        materials.clear();
        assertEquals(Set.of("minecraft:stone"), slow.palette());
        var ship = new ShipSimulation(slow);
        assertFalse(ship.board(ShipSimulation.VACANT, PILOT));
        assertTrue(ship.board(3, PILOT));
        assertFalse(ship.board(4, PASSENGER));
        Pose pose = ORIGIN;
        for (int i = 0; i < 20; i++) {
            ship.input(3, Keys.FORWARD);
            pose = ship.tick(pose, id -> 0, next -> true).pose();
        }
        assertEquals(1.95, pose.z(), 1e-10);
    }

    @Test void movingCrewCannotBeBuriedByAnEditor() {
        var ship = new ShipSimulation(SPEC);
        ship.board(1, PASSENGER);
        ship.board(2, PASSENGER);
        ship.input(1, Keys.FORWARD | Keys.LEFT);
        for (int i = 0; i < 10; i++) ship.tick(ORIGIN, id -> 0, pose -> fail("parked ship"));
        assertEquals(Interior.Result.BLOCKED, ship.place(2, "minecraft:bookshelf", p -> Optional.of(SHELF)));
        assertTrue(ship.blocks().isEmpty());
        ship.leave(1);
        for (int i = 0; i < 3; i++) ship.tick(ORIGIN, id -> fail("idle heading"), pose -> fail("parked ship"));
        assertEquals(Interior.Result.APPLIED, ship.place(2, "minecraft:bookshelf", p -> Optional.of(SHELF)));
    }

    @Test void stoppingTheDriveContinuesCabinMotionAndDropsStaleThrottle() {
        var ship = new ShipSimulation(SPEC);
        ship.board(1, PILOT);
        ship.board(2, PASSENGER);
        ship.input(1, Keys.FORWARD | Keys.UP | Keys.RIGHT);
        var anchor = ship.tick(ORIGIN, id -> 0, pose -> true).pose();
        assertNotEquals(ORIGIN, anchor);
        ship.halt();
        ship.input(2, Keys.FORWARD);
        ship.tickCabin(anchor, id -> anchor.yaw());
        ship.visitCrew((id, feet) -> {
            if (id == 1) assertEquals(SPEC.deck().helm(), feet);
            else assertTrue(feet.z() > SPEC.deck().entry().z());
        });
        assertEquals(1, ship.pilot());
        assertEquals(anchor, ship.tick(anchor, id -> 0, pose -> fail("old throttle survived")).pose());
        ship.input(1, Keys.FORWARD);
        assertNotEquals(anchor, ship.tick(anchor, id -> 0, pose -> true).pose());
    }

    @Test void aSimulatedHourWithEightCrewKeepsRidersOnDeckAndMatchesAnUnladenShip() {
        var full = new ShipSimulation(SPEC);
        var single = new ShipSimulation(SPEC);
        full.restore(Map.of(SHELF, "minecraft:bookshelf"));
        var room = new Interior(SPEC);
        room.restore(full.blocks());
        assertTrue(full.board(1, PILOT));
        assertTrue(single.board(1, PILOT));
        for (int id = 2; id <= SPEC.capacity(); id++) assertTrue(full.board(id, PASSENGER));
        Pose first = ORIGIN;
        Pose second = ORIGIN;
        for (int i = 0; i < 72_000; i++) {
            if (i % Keys.HEARTBEAT_TICKS == 0) {
                int keys = Keys.FORWARD | (i % 1000 < 500 ? Keys.RIGHT : Keys.LEFT);
                full.input(1, keys);
                single.input(1, keys);
                for (int id = 2; id <= SPEC.capacity(); id++) {
                    full.input(id, Keys.FORWARD | ((i + id) % 39 == 0 ? Keys.UP : 0));
                }
            }
            first = full.tick(first, id -> 47.0 * id, next -> true).pose();
            second = single.tick(second, id -> fail("pilot needs no view lookup"), next -> true).pose();
            assertEquals(first, second);
            if (i % 20 == 0) {
                full.visitCrew((id, feet) -> {
                    if (id != full.pilot()) assertTrue(room.clear(feet), "rider left deck");
                    else assertEquals(SPEC.deck().helm(), feet);
                });
            }
        }
        assertEquals(1, full.blocks().size());
    }
}

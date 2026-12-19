package dev.starship.core;

import dev.starship.core.controls.Keys;
import dev.starship.core.design.DaylightSpec;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.core.interior.Interior;
import dev.starship.core.simulation.ShipSimulation;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static dev.starship.core.simulation.ShipSimulation.Role.PASSENGER;
import static dev.starship.core.simulation.ShipSimulation.Role.PILOT;
import static org.junit.jupiter.api.Assertions.*;

class SimulationTest {
    private static final Pose ORIGIN = new Pose(1, 2, 3, 0);
    private final ShipSimulation ship = new ShipSimulation(DaylightSpec.INSTANCE);

    private Pose advance(Pose pose) {
        return ship.tick(pose, id -> pose.yaw(), next -> true).pose();
    }

    private Map<Integer, Point> seats() {
        var result = new LinkedHashMap<Integer, Point>();
        ship.visitCrew(result::put);
        return result;
    }

    @Test void onePilotAndEightSeatsIncludingHandoverWhenFull() {
        assertTrue(ship.board(1, PILOT));
        assertFalse(ship.board(2, PILOT));
        for (int i = 2; i <= 8; i++) assertTrue(ship.board(i, PASSENGER));
        assertFalse(ship.board(9, PASSENGER));
        assertTrue(ship.board(1, PASSENGER));
        assertEquals(ShipSimulation.VACANT, ship.pilot());
        assertTrue(ship.board(2, PILOT));
        assertEquals(8, seats().size());
    }

    @Test void cannotReuseInputAfterChangingRoleOrDisconnecting() {
        ship.input(1, Keys.FORWARD);
        ship.board(1, PILOT);
        assertEquals(ORIGIN, advance(ORIGIN));
        ship.input(1, Keys.FORWARD);
        assertNotEquals(ORIGIN, advance(ORIGIN));
        ship.board(1, PASSENGER);
        assertEquals(ORIGIN, advance(ORIGIN));
        assertEquals(DaylightSpec.INSTANCE.deck().entry(), seats().get(1));
        ship.board(1, PILOT);
        ship.input(1, Keys.FORWARD);
        ship.leave(1);
        ship.board(1, PILOT);
        assertEquals(ORIGIN, advance(ORIGIN));
    }

    @Test void silenceTimesOutAndStopsTheShip() {
        ship.board(1, PILOT);
        ship.input(1, Keys.FORWARD);
        Pose p = ORIGIN;
        for (int i = 0; i < 30; i++) p = advance(p);
        assertTrue(p.z() > ORIGIN.z());
        assertEquals(p, advance(p));
    }

    @Test void blockedMoveDoesNotCommitPoseOrRetainVelocity() {
        ship.board(1, PILOT);
        ship.input(1, Keys.FORWARD | Keys.RIGHT);
        var step = ship.tick(ORIGIN, id -> 0, next -> false);
        assertTrue(step.blocked());
        assertEquals(ORIGIN, step.pose());
        ship.input(1, 0);
        assertEquals(ORIGIN, ship.tick(ORIGIN, id -> 0, next -> fail("idle hull queried terrain")).pose());
    }

    @Test void riderMovementDoesNotDependOnPilotTickOrder() {
        var other = new ShipSimulation(DaylightSpec.INSTANCE);
        ship.board(1, PILOT);
        ship.board(2, PASSENGER);
        other.board(2, PASSENGER);
        other.board(1, PILOT);
        for (var instance : new ShipSimulation[]{ship, other}) {
            instance.input(1, Keys.RIGHT);
            instance.input(2, Keys.FORWARD);
            instance.tick(ORIGIN, id -> 0, next -> true);
        }
        var positions = new LinkedHashMap<Integer, Point>();
        other.visitCrew(positions::put);
        assertEquals(seats(), positions);
        assertEquals(0, seats().get(2).x(), 1e-9);
    }

    @Test void stationaryPassengersDoNotProduceUpdates() {
        ship.board(3, PASSENGER);
        long revision = ship.crewRevision();
        advance(ORIGIN);
        assertEquals(revision, ship.crewRevision());
        ship.input(3, Keys.FORWARD);
        advance(ORIGIN);
        assertTrue(ship.crewRevision() > revision);
    }

    @Test void rejectInvalidEditorsBeforeRaycastAndThrottleRepeats() {
        ship.board(1, PILOT);
        ship.board(2, PASSENGER);
        for (int id : new int[]{1, 3}) {
            assertEquals(Interior.Result.UNCHANGED, ship.remove(id, p -> fail("unauthorized raycast")));
        }
        Cell target = new Cell(1, 0, -10);
        assertEquals(Interior.Result.APPLIED, ship.place(2, "minecraft:bookshelf", p -> Optional.of(target)));
        assertEquals(Interior.Result.UNCHANGED, ship.remove(2, p -> fail("repeat raycast")));
        for (int i = 0; i < 3; i++) advance(ORIGIN);
        assertEquals(Interior.Result.APPLIED, ship.remove(2, p -> Optional.of(target)));
    }

    @Test void reloadKeepsDecorButDiscardsSessions() {
        ship.board(1, PILOT);
        ship.input(1, Keys.RIGHT);
        advance(ORIGIN);
        var saved = Map.of(new Cell(1, 0, -10), "minecraft:iron_block");
        ship.restore(saved);
        assertEquals(saved, ship.blocks());
        assertEquals(ShipSimulation.VACANT, ship.pilot());
        assertTrue(seats().isEmpty());
        assertEquals(ORIGIN, advance(ORIGIN));
    }
}

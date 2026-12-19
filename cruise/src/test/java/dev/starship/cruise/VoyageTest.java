package dev.starship.cruise;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Pose;
import java.util.HashSet;
import org.junit.jupiter.api.Test;

import static dev.starship.cruise.Voyage.Action.*;
import static dev.starship.cruise.Voyage.Clearance;
import static dev.starship.cruise.Voyage.Phase;
import static org.junit.jupiter.api.Assertions.*;

class VoyageTest {
    private static final Pose ORIGIN = new Pose(0, 100, 0, 0);
    private static final CruiseDrive DRIVE = new CruiseDrive(1024, 128, 1_000_000, 100, 30);

    private static Voyage forward(int distance) {
        return new Voyage(DRIVE, ORIGIN, CruiseDrive.ahead(ORIGIN, distance));
    }

    private static Clearance unexpected() {
        return fail("Unexpected world query");
    }

    @Test void noWorldQueryBeforeArrivalAndExactlyOneTransfer() {
        var flight = forward(16384);
        assertEquals(320, flight.remainingTicks());
        for (int t = 1; t < 320; t++) {
            assertEquals(NONE, flight.tick(VoyageTest::unexpected, true));
            assertEquals(t < 220 ? Phase.CRUISING : Phase.APPROACH, flight.phase());
            assertEquals(16384 - t * 51.2, flight.remaining(), 1e-8);
        }
        assertEquals(NONE, flight.tick(() -> Clearance.PENDING, true));
        assertEquals(Phase.WAITING, flight.phase());
        assertEquals(0, flight.remaining());
        assertEquals(TRANSFER, flight.tick(() -> Clearance.CLEAR, false));
        assertEquals(Phase.SYNCING, flight.phase());
        assertEquals(NONE, flight.cancel());
        for (int t = 0; t < 4; t++) assertEquals(NONE, flight.tick(VoyageTest::unexpected, true));
        assertEquals(NONE, flight.tick(VoyageTest::unexpected, false));
        assertEquals(ARRIVED, flight.tick(VoyageTest::unexpected, true));
        assertEquals(Phase.FINISHED, flight.phase());
        assertEquals(NONE, flight.tick(VoyageTest::unexpected, true));
    }

    @Test void stopBeforeCommitAndIgnoreLateReplies() {
        for (int ticks : new int[]{0, 15, 70, 81}) {
            var flight = forward(4096);
            for (int i = 0; i < ticks; i++) flight.tick(() -> Clearance.PENDING, false);
            assertEquals(CANCELLED, flight.cancel());
            assertEquals(NONE, flight.cancel());
            assertEquals(NONE, flight.tick(VoyageTest::unexpected, true));
        }
    }

    @Test void shortTripStillChecksFinalClearance() {
        var flight = forward(128);
        assertTrue(flight.preparing());
        assertEquals(3, flight.remainingTicks());
        for (int i = 0; i < 2; i++) flight.tick(VoyageTest::unexpected, false);
        assertEquals(BLOCKED, flight.tick(() -> Clearance.BLOCKED, true));
        assertEquals(NONE, flight.tick(VoyageTest::unexpected, false));
    }

    @Test void slowTerrainAndSlowClientHaveDifferentOutcomes() {
        var blocked = forward(128);
        var landed = forward(128);
        for (int i = 0; i < 2; i++) {
            blocked.tick(VoyageTest::unexpected, false);
            landed.tick(VoyageTest::unexpected, false);
        }
        assertEquals(TRANSFER, landed.tick(() -> Clearance.CLEAR, false));
        for (int i = 1; i < DRIVE.waitTicks(); i++) {
            assertEquals(NONE, blocked.tick(() -> Clearance.PENDING, false));
            assertEquals(NONE, landed.tick(VoyageTest::unexpected, false));
        }
        assertEquals(TIMED_OUT, blocked.tick(() -> Clearance.PENDING, false));
        assertEquals(SYNC_TIMEOUT, landed.tick(VoyageTest::unexpected, false));
        assertEquals(NONE, landed.cancel());
    }

    @Test void distancesAreHorizontalBoundedAndRespectHeading() {
        assertThrows(IllegalArgumentException.class, () -> forward(127));
        assertThrows(IllegalArgumentException.class, () -> forward(1_000_001));
        assertThrows(IllegalArgumentException.class, () -> new Voyage(DRIVE, ORIGIN, new Pose(0, 150, 129, 0)));
        assertThrows(IllegalArgumentException.class, () -> new Voyage(DRIVE, ORIGIN, new Pose(0, 100, 129, 90)));
        assertThrows(IllegalArgumentException.class, () -> new CruiseDrive(0, 1, 10, 1, 1));
        var start = new Pose(500, 100, -500, 90);
        var end = CruiseDrive.ahead(start, 4096);
        assertEquals(-3596, end.x(), 1e-7);
        assertEquals(-500, end.z(), 1e-7);
        for (int yaw = 0; yaw < 360; yaw++) {
            var border = new Pose(-28_000_000, 300, -28_000_000, yaw);
            assertEquals(3, new Voyage(DRIVE, border, CruiseDrive.ahead(border, 128)).remainingTicks());
        }
    }

    @Test void negativeCoordinatesAndTurnedHullNeedEveryColumn() {
        var hull = new Box(-4.375, -1.125, -19, 5.25, 4.25, 19);
        assertEquals(8, ChunkArea.around(hull.transformed(ORIGIN), 1).size());
        var area = ChunkArea.around(hull.transformed(new Pose(-16, 100, -32, 45)), 1);
        assertEquals(new ChunkArea(-3, -4, 0, -1), area);
        var columns = new HashSet<String>();
        for (int i = 0; i < area.size(); i++) columns.add(area.x(i) + "/" + area.z(i));
        assertEquals(16, columns.size());
        assertThrows(IllegalArgumentException.class, () -> new ChunkArea(-40, 0, 0, 1));
    }
}

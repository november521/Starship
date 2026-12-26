package dev.starship.cruise;

import dev.starship.core.geometry.Pose;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static dev.starship.cruise.Voyage.Action.*;
import static dev.starship.cruise.Voyage.Clearance.PENDING;
import static dev.starship.cruise.Voyage.Clearance.CLEAR;
import static org.junit.jupiter.api.Assertions.*;

class JumpSequenceTest {
    private static final Pose START = new Pose(-3000, 91, -19, -37);
    private static JumpSequence jump(double distance) {
        return new JumpSequence(START, new Pose(START.x() + distance, START.y(), START.z(), START.yaw()));
    }

    @Test void noIntermediateMovementAndSameChargeAndCurtainForEveryDistance() {
        for (int distance : new int[] {128, 4096, 16384, 1_000_000}) {
            var j = jump(distance);
            var inspections = new AtomicInteger();
            int stream = 0;
            for (int tick = 1; tick <= 150; tick++) {
                var edge = j.tick(() -> { inspections.incrementAndGet(); return CLEAR; }, true);
                assertEquals(tick == 68 ? TRANSFER : tick == 90 ? ARRIVED : NONE, edge);
                assertEquals(tick >= 68, j.committed());
                if (j.phase() == JumpSequence.Phase.ENTRY || j.phase() == JumpSequence.Phase.EXIT) stream++;
                if (j.committed()) assertEquals(NONE, j.cancel());
            }
            assertEquals(30, stream);
            assertEquals(2, inspections.get());
        }
    }

    @Test void obstructionOrLostReadinessOnFinalCheckNeverCommits() {
        for (var state : new Voyage.Clearance[] {Voyage.Clearance.BLOCKED, PENDING}) {
            var j = jump(4096);
            for (int i = 1; i < 68; i++) assertEquals(NONE, j.tick(() -> CLEAR, false));
            assertEquals(BLOCKED, j.tick(() -> state, false));
            assertFalse(j.committed());
            assertEquals(NONE, j.tick(() -> CLEAR, true));
        }
    }

    @Test void cancellationWorksUpToLastPrecommitTickIncludingTheLoadWait() {
        for (int cancel = 0; cancel < 97; cancel++) {
            var j = jump(16384);
            for (int i = 0; i < cancel; i++) {
                var state = i < 89 ? PENDING : CLEAR;
                assertEquals(NONE, j.tick(() -> state, false));
            }
            assertEquals(CANCELLED, j.cancel(), "tick " + cancel);
            assertFalse(j.committed());
            assertEquals(NONE, j.tick(() -> CLEAR, true));
        }
    }

    @Test void loadTimeoutAndSyncTimeoutAreOnOppositeSidesOfCommit() {
        var before = jump(4096);
        for (int i = 0; i < 658; i++) assertEquals(NONE, before.tick(() -> PENDING, false));
        assertEquals(TIMED_OUT, before.tick(() -> PENDING, false));
        assertFalse(before.committed());
        var after = jump(4096);
        for (int i = 1; i < 689; i++) assertEquals(i == 68 ? TRANSFER : NONE, after.tick(() -> CLEAR, false));
        assertEquals(SYNC_TIMEOUT, after.tick(() -> Voyage.Clearance.BLOCKED, false));
        assertTrue(after.committed());
        assertEquals(NONE, after.tick(() -> CLEAR, true));
    }

    @Test void destinationsMustRemainInRangeAtCurrentAltitudeAndHeading() {
        assertThrows(IllegalArgumentException.class, () -> jump(127.99));
        assertThrows(IllegalArgumentException.class, () -> jump(1_000_001));
        assertThrows(IllegalArgumentException.class, () -> new JumpSequence(START, new Pose(0, 90, 0, -37)));
        assertThrows(IllegalArgumentException.class, () -> new JumpSequence(START, new Pose(0, 91, 0, 37)));
    }
}

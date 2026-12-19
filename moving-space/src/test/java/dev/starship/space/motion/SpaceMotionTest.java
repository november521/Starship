package dev.starship.space.motion;

import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SpaceMotionTest {
    private static final Pose ORIGIN = new Pose(0, 0, 0, 0);

    private static void assertNear(Point expected, Point actual, double tolerance) {
        assertEquals(expected.x(), actual.x(), tolerance, "x");
        assertEquals(expected.y(), actual.y(), tolerance, "y");
        assertEquals(expected.z(), actual.z(), tolerance, "z");
    }

    @Test void stoppedPlatformDoesNotAccumulateRoundTripError() {
        Pose stopped = new Pose(-120.5, 72.25, 96, 37);
        Point feet = new Point(-121.2, 73.25, 94.1);
        assertEquals(feet, new SpaceMotion(stopped, stopped).carry(feet));
        Pose equivalent = new Pose(stopped.x(), stopped.y(), stopped.z(), -323);
        assertEquals(feet, new SpaceMotion(stopped, equivalent).carry(feet));
        assertEquals(0.0, new SpaceMotion(stopped, equivalent).yawDeltaDegrees());
    }

    @Test void translationIncludesLiftAndDoesNotRotateWithTheHeading() {
        SpaceMotion step = new SpaceMotion(new Pose(3, 64, -7, 90), new Pose(1, 65.5, -6, 90));
        assertEquals(new Point(8, 67, -5), step.carry(new Point(10, 65.5, -6)));
    }

    @Test void quarterTurnUsesThePlatformPivotAndPositiveYawTurnsForwardToMinusX() {
        var step = new SpaceMotion(new Pose(8, 90, -7, 0), new Pose(10, 91, -8, 90));
        assertNear(new Point(10, 91, -8), step.carry(new Point(8, 90, -7)), 1e-12);
        assertNear(new Point(6, 93, -8), step.carry(new Point(8, 92, -3)), 1e-12);
        assertNear(new Point(10, 91, -5), step.carry(new Point(11, 90, -7)), 1e-12);
    }

    @Test void shortestTurnCrossesTheYawSeamInBothDirections() {
        Pose left = new Pose(0, 0, 0, 179.5);
        Pose right = new Pose(0, 0, 0, -179.5);
        assertEquals(1, new SpaceMotion(left, right).yawDeltaDegrees());
        assertEquals(-1, new SpaceMotion(right, left).yawDeltaDegrees());
        assertEquals(-180, new SpaceMotion(ORIGIN, new Pose(0, 0, 0, 180)).yawDeltaDegrees());
        assertEquals(-180, new SpaceMotion(ORIGIN, new Pose(0, 0, 0, -180)).yawDeltaDegrees());
    }

    @Test void carriedPointMatchesTheCoreTransformNearWorldBorders() {
        Random random = new Random(712419);
        for (int i = 0; i < 2_000; i++) {
            Pose start = new Pose(random.nextDouble(-29e6, 29e6), 74, random.nextDouble(-29e6, 29e6),
                    random.nextDouble(-180, 180));
            Pose end = new Pose(start.x() + .7, 73.8, start.z() - .4, random.nextDouble(-180, 180));
            Point local = new Point(random.nextDouble(-15, 15), -10.5, random.nextDouble(-60, 60));
            Point carried = new SpaceMotion(start, end).carry(start.world(local));
            assertNear(local, end.local(carried), 2e-8);
        }
    }

    @Test void pointSixtyBlocksFromPivotTracksAFullTurnAtTwelveDegreesPerSecond() {
        Point local = new Point(0, 1, 60);
        double degreesPerTick = 12.0 / 20;
        double chord = 2 * local.z() * Math.sin(Math.toRadians(degreesPerTick) / 2);
        Point feet = local;
        Pose previous = ORIGIN;
        for (int tick = 1; tick <= 600; tick++) {
            Pose next = new Pose(0, 0, 0, Math.IEEEremainder(tick * degreesPerTick, 360));
            Point carried = new SpaceMotion(previous, next).carry(feet);
            assertNear(local, next.local(carried), 1e-9);
            assertEquals(chord, Math.hypot(carried.x() - feet.x(), carried.z() - feet.z()), 1e-9);
            feet = carried;
            previous = next;
        }
        assertNear(local, feet, 1e-9);
    }

    @Test void missingPosesAndPointsAreRejected() {
        assertThrows(NullPointerException.class, () -> new SpaceMotion(null, ORIGIN));
        assertThrows(NullPointerException.class, () -> new SpaceMotion(ORIGIN, null));
        SpaceMotion idle = new SpaceMotion(ORIGIN, ORIGIN);
        assertThrows(NullPointerException.class, () -> idle.carry(null));
    }
}

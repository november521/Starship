package dev.starship.cruise;

import dev.starship.core.geometry.Pose;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CruiseCourseTest {
    private static final Pose START = new Pose(3.5, 125, -17, 0);

    private static CruiseCourse free(double bow) {
        return new CruiseCourse(START, bow, 20, 64, null, false);
    }

    @Test void twoModelAxesStayLevelAndOnlyAdvanceOneTickAtATime() {
        for (int offset : new int[] {0, 90}) {
            var ship = free(offset);
            var position = START;
            double last = 0;
            for (int tick = 0; tick < 350; tick++) {
                var next = ship.advance(position, 128, 64);
                double v = Voyage.distance(position, next) * 20;
                assertTrue(v <= 64.00001 && Math.abs(last - v) <= 1.60001);
                assertEquals(START.y(), next.y());
                assertEquals(START.yaw(), next.yaw());
                assertEquals(offset == 0 ? START.x() : START.z(), offset == 0 ? next.x() : next.z(), 1e-6);
                position = next;
                last = v;
            }
            assertTrue(offset == 0 ? position.z() > 1024 : position.x() < -1024);
            assertEquals(64, ship.speed(), 1e-6);
            assertFalse(ship.arrived(position));
        }
    }

    @Test void stoppingDistanceIsConservativeEvenWithDelayedSamples() {
        for (int cap = 1; cap <= 64; cap++) {
            double distance = CruiseCourse.required(cap);
            assertEquals(cap, CruiseCourse.permitted(distance), 1e-6);
            var course = free(0);
            var at = START;
            for (int i = 0; i < 70; i++) at = course.advance(at, 128, cap);
            var danger = at.z() + distance;
            for (int i = 0; i < 11; i++) at = course.advance(at, 128, cap);
            for (int i = 0; i < 120; i++) {
                var next = course.advance(at, danger - at.z(), cap);
                assertTrue(next.z() >= at.z() && danger - next.z() >= 15.999);
                at = next;
            }
            assertEquals(0, course.speed(), .001);
        }
    }

    @Test void finiteTargetsTurnAlongShortestArcThenStopAtTheExactCoordinate() {
        for (int offset : new int[] {0, 90}) for (int degree = -175; degree <= 180; degree += 5) {
            double yaw = Math.toRadians(degree);
            var target = new Pose(START.x() - Math.sin(yaw) * 1024, START.y(), START.z() + Math.cos(yaw) * 1024, 0);
            var course = new CruiseCourse(START, offset, 30, 32, target, true);
            assertTrue(course.automatic());
            Pose at = START;
            for (int i = 0; i < 121; i++) {
                var turn = course.align(at);
                assertTrue(Math.abs(Math.IEEEremainder(turn.yaw() - at.yaw(), 360)) <= 1.50001);
                assertEquals(0, Voyage.distance(at, turn));
                at = turn;
            }
            assertSame(at, course.align(at));
            for (int tick = 0; tick < 700 && !course.arrived(at); tick++) {
                var next = course.advance(at, Double.POSITIVE_INFINITY, 64);
                assertTrue(course.remaining(next) <= course.remaining(at));
                assertTrue(Voyage.distance(next, at) <= 1.60001);
                at = next;
            }
            assertEquals(target.x(), at.x(), 1e-8);
            assertEquals(target.z(), at.z(), 1e-8);
            assertEquals(0, course.speed());
            assertSame(at, course.advance(at, 128, 64));
        }
    }

    @Test void slowestViewCanThrottleStopAndRecoverWithoutTeleporting() {
        var course = free(0);
        var at = START;
        for (int limit : new int[] {64, 16, 0, 32, 64}) {
            for (int i = 0; i < 80; i++) at = course.advance(at, 128, limit);
            assertEquals(limit, course.speed(), 1e-6);
            for (int i = 0; i < 3; i++) {
                at = course.advance(at, 128, 0);
                double slow = course.speed();
                at = course.advance(at, 128, 64);
                assertTrue(course.speed() <= slow);
            }
        }
    }

    @Test void invalidSpeedAltitudeDistanceAndYawRateAreRejected() {
        for (var to : new Pose[] {START, new Pose(3.5, 126, 42, 0), new Pose(4, 125, 1000001, 0)}) {
            assertThrows(IllegalArgumentException.class, () -> new CruiseCourse(START, 0, 20, 64, to, false));
        }
        assertThrows(IllegalArgumentException.class, () -> new CruiseCourse(START, 0, 20, 65, null, false));
        assertThrows(IllegalArgumentException.class, () -> new CruiseCourse(START, 0, 0, 32, null, false));
    }
}

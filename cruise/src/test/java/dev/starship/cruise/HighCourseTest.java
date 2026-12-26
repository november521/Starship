package dev.starship.cruise;

import dev.starship.core.geometry.Pose;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HighCourseTest {
    private static final Pose START = new Pose(-328.25, 330, 4096.75, 181);
    private static final double SKY = Double.POSITIVE_INFINITY;

    @Test void serverIntegratesBothHullsAtExactly256AcrossNegativeCoordinates() {
        for (double bow : new double[] {0, 90}) {
            var course = new CruiseCourse(START, bow, 24, CruiseCourse.HIGH, null, true);
            var p = START;
            for (int i = 0; i < 65; i++) p = course.advance(p, SKY, 500);
            assertEquals(256, course.speed());
            var origin = p;
            for (int i = 0; i < 6000; i++) {
                var next = course.advance(p, SKY, 256);
                assertEquals(12.8, Voyage.distance(next, p), 1e-9);
                assertEquals(START.y(), next.y());
                p = next;
            }
            assertEquals(76800, Voyage.distance(origin, p), 1e-6);
        }
    }

    @Test void waypointBrakingIsMonotoneAndNeverOvershootsEvenAtTheBorder() {
        var start = new Pose(29_999_100.125, 360, -29_999_100.75, 17);
        for (double d : new double[] {8, 8.001, 31.75, 255, 300.25, 683, 8192.75, 999_999.75}) {
            var goal = new Pose(start.x() - .6 * d, start.y(), start.z() + .8 * d, start.yaw());
            var route = new CruiseCourse(start, 90, 30, 256, goal, true);
            assertTrue(route.high());
            assertEquals(goal.x(), route.target().x());
            assertEquals(goal.z(), route.target().z());
            Pose p = start;
            for (int i = 0; i < 241; i++) p = route.align(p);
            assertSame(p, route.align(p));
            for (int i = 0; i < 80_000 && !route.arrived(p); i++) {
                var step = route.advance(p, SKY, 256);
                assertTrue(route.remaining(step) <= route.remaining(p));
                assertTrue(Voyage.distance(p, step) <= 12.80000001);
                p = step;
            }
            assertEquals(goal.x(), p.x(), 1e-5);
            assertEquals(goal.z(), p.z(), 1e-5);
            assertEquals(0, route.speed());
        }
    }

    @Test void rotatedLongHullReservesTheArrivalHeadingRatherThanTheDepartureHeading() {
        var start = new Pose(8, 328, 8, 0);
        var goal = new Pose(8, 328, 8200, 0);
        var route = new CruiseCourse(start, 90, 24, 256, goal, true);
        assertEquals(-90, route.target().yaw());
        var hull = new dev.starship.core.geometry.Box(-60, -4, -15, 60, 20, 15);
        var reserved = ChunkArea.around(hull.transformed(route.target()), 1);
        assertTrue(reserved.maxZ() - reserved.minZ() > reserved.maxX() - reserved.minX());
        Pose p = start;
        for (int i = 0; i < 160; i++) p = route.align(p);
        for (int i = 0; i < 800 && !route.arrived(p); i++) p = route.advance(p, SKY, 256);
        assertTrue(route.arrived(p));
        assertEquals(reserved, ChunkArea.around(hull.transformed(p), 1));
        assertNotEquals(reserved, ChunkArea.around(hull.transformed(goal), 1));
    }

    @Test void aSlowViewCanReduceSpeedAndLossOfSightStopsBeforeTheSurveyEdge() {
        var route = new CruiseCourse(START, 0, 30, 256, null, false);
        var p = START;
        for (int i = 0; i < 80; i++) p = route.advance(p, SKY, 256);
        assertEquals(256, route.speed());
        var lastClear = p;
        for (int i = 0; i < 70; i++) {
            double v = route.speed();
            p = route.advance(p, SKY, 0);
            assertTrue(route.speed() <= v);
        }
        assertTrue(Voyage.distance(lastClear, p) < 342);
        for (int i = 0; i < 3; i++) assertSame(p, route.advance(p, SKY, 128));
        for (int i = 0; i < 60; i++) p = route.advance(p, SKY, 128);
        assertEquals(128, route.speed());
    }

    @Test void terrainEncodingPreservesHeightAndUsesOneFixedSizeSampleArray() {
        for (int h = -64; h < 384; h++) for (int rgb : new int[] {0, 0xffffff, 0x135abc, 0x466cf0, 0x9ec9e0}) {
            int value = SurfaceTile.pack(h, rgb);
            assertNotEquals(SurfaceTile.EMPTY, value);
            assertEquals(h, SurfaceTile.y(value));
            assertEquals(rgb & 0xfefefe, SurfaceTile.color(value));
        }
        assertThrows(IllegalArgumentException.class, () -> new SurfaceTile(0, 0, new int[255]));
    }

    @Test void tileKeysDoNotAliasOnEitherSideOfZeroOrAtTheWorldBorder() {
        var seen = new java.util.HashSet<Long>();
        for (int x : new int[] {-234375, -2, -1, 0, 1, 234375}) {
            assertEquals(x, SurfaceTile.index(x * SurfaceTile.SIZE));
            assertEquals(x - 1, SurfaceTile.index(x * SurfaceTile.SIZE - .01));
            for (int z : new int[] {-234375, -1, 0, 1, 234375}) assertTrue(seen.add(SurfaceTile.key(x, z)));
        }
    }
}

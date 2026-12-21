package dev.starship.client;

import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class HullSightTest {
    private static HullMesh.Batch target(int deck, float x, float z) {
        return new HullMesh.Batch(deck, 0, 0, x - .01f, 2.99f, z - .01f, x + .01f, 3.01f, z + .01f,
                new float[0], new int[0], new float[0], new byte[0], null);
    }

    @Test void bulkheadsDoNotExtendOutsideTheSideWindows() {
        // The camera crosses the chart-room station in open space, then
        // looks into the mess window. The reverse view must also work.
        for (int side : new int[]{-1, 1}) {
            var outside = new HullSight(side * 25, 3, 9);
            assertTrue(outside.visible(target(2, 0, 0), 0));
            assertTrue(new HullSight(0, 3, 0).visible(target(0, side * 25, 9), 2));
            // The sight line enters the forward window after passing the
            // mess station outside. It never goes through an interior door.
            assertTrue(new HullSight(side * 25, 3, 0).visible(target(2, 0, 9), 0));
            assertTrue(new HullSight(0, 3, 9).visible(target(0, side * 25, 0), 2));
        }
    }

    @Test void aWindowDoesNotBypassAnInteriorBulkhead() {
        var outside = new HullSight(25, 3, 8);
        assertFalse(outside.visible(target(2, 0, -6), 0));
        assertFalse(new HullSight(0, 3, -6).visible(target(0, 25, 8), 2));
        assertFalse(new HullSight(0, 3, 0).visible(target(2, 4, 9), 2));
    }

    @Test void projectionKeepsAnOffAxisViewThroughAnOpenDoorInEitherDirection() {
        assertTrue(HullSight.through(0, 2, 3, 5,
                1, -1, 1, -2, -.8f, 1.5f, 0, 2, 1.4f, 2));
        assertTrue(HullSight.through(0, -2, -5, -3,
                1, -1, 1, -2, -.8f, 1.5f, 0, 2, 1.4f, 2));
        assertFalse(HullSight.through(0, 2, 3, 5,
                1, -1, 1, 2, 5, 1.5f, 0, 2, 1.4f, 2));
        assertFalse(HullSight.through(0, -2, -5, -3,
                1, -1, 1, -2, -.8f, 1.5f, 0, 2, 4, 6));
    }

    @Test void noFalseNegativeForSightLinesThatCrossThePane() {
        var r = new Random(71);
        for (int i = 0; i < 20_000; i++) {
            float x = r.nextFloat(-7, 7), y = r.nextFloat(-5, 5);
            float z = r.nextFloat(-20, 20);
            float side = r.nextBoolean() ? -1 : 1;
            float depth = r.nextFloat(.01f, 12);
            float factor = r.nextFloat(1.001f, 16);
            float tx = x + (r.nextFloat(-.99f, .99f) - x) * factor;
            float ty = y + (r.nextFloat(.01f, 2.49f) - y) * factor;
            float tz = z + side * depth * factor;
            assertTrue(HullSight.through(z, z + side * depth, tz - .1f, tz + .3f,
                    x, -1, 1, tx - .1f, tx + .3f, y, 0, 2.5f, ty - .12f, ty + .12f));
        }
    }

    @Test void visibilityNeedsTheRightDeckAndAnUninterruptedSightLine() {
        var studio = new HullSight(0, 3.12f, -20);
        assertTrue(studio.decoration(2, 2, 1.5f, -23));
        assertFalse(studio.decoration(2, 1, -3.5f, -11));
        assertFalse(studio.decoration(2, 1, -10.5f, -26));
        var mess = new HullSight(-3, 3.12f, -2);
        assertFalse(mess.decoration(2, -3, 1.5f, -23));
        assertTrue(new HullSight(0, 3.12f, -2).decoration(2, 1, 1.5f, -25));
        assertFalse(new HullSight(0, 12, -22).decoration(0, 1, -3.5f, -12));
        assertTrue(new HullSight(0, -15, -22).decoration(0, 1, -9.5f, -26));
        assertTrue(new HullSight(6.7f, 3, .1f).decoration(0, 1, 1.5f, -23));
    }

    @Test void baffleTestNeverOccludesAnExposedCorner() {
        var r = new Random(13);
        int accepted = 0;
        for (int i = 0; i < 10_000; ++i) {
            float x = r.nextFloat(-7, 7), y = r.nextFloat(-5, 5), z = r.nextFloat(-20, 20);
            float plane = z + r.nextFloat(.1f, 10) * (r.nextBoolean() ? -1 : 1);
            float a = r.nextFloat(-4, 4), b = r.nextFloat(-5, 5), c = r.nextFloat(-25, 25);
            if (!HullSight.covered(z, plane, c, c + 1,
                    x, -3, 3, a, a + 1, y, -2, 2, b, b + 1)) continue;
            accepted++;
            for (int j = 0; j < 8; j++) {
                float fraction = (plane - z) / (c + ((j >> 2) & 1) - z);
                assertTrue(fraction > 0 && fraction < 1);
                assertTrue(Math.abs(x + (a + (j & 1) - x) * fraction) <= 3.0001f);
                assertTrue(Math.abs(y + (b + ((j >> 1) & 1) - y) * fraction) <= 2.0001f);
            }
        }
        assertTrue(accepted > 100);
    }

    @Test void compassSpeedAndOutOfRangeReadout() {
        assertEquals(2, HullView.digit(1, 270, 0));
        assertEquals(7, HullView.digit(2, 270, 0));
        assertEquals(0, HullView.digit(3, 270, 0));
        assertEquals(0, HullView.digit(4, 310, 14));
        assertEquals(1, HullView.digit(5, 310, 14));
        assertEquals(4, HullView.digit(6, 310, 14));
        assertEquals(10, HullView.digit(4, 80, 1200));
        assertThrows(IllegalArgumentException.class, () -> HullView.digit(7, 0, 0));
    }
}

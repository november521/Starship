package dev.starship.client;

import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** D3 local coordinates. The four bulkheads share an opening down the centreline. */
final class EngineeringSightTest {
    private static HullMesh.Batch box(float x, float y, float z, float dx, float dz) {
        return new HullMesh.Batch(3, 0, 0, x - dx, y - .01f, z - dz, x + dx, y + .01f, z + dz,
                new float[0], new int[0], new float[0], new byte[0], null);
    }

    private static HullMesh.Batch point(float x, float y, float z) {
        return box(x, y, z, .01f, .01f);
    }

    @Test void fourOpeningsKeepSightLinesInBothDirections() {
        // Both endpoints lie within the real aperture, so the entire segment does too.
        var random = new Random(831);
        for (int i = 0; i < 2_000; i++) {
            float x = random.nextFloat(-1.18f, 1.18f), y = random.nextFloat(-3.33f, -.96f);
            float tx = random.nextFloat(-1.18f, 1.18f), ty = random.nextFloat(-3.33f, -.96f);
            assertTrue(new HullSight(x, y, -30).visible(point(tx, ty, 1), 3));
            assertTrue(new HullSight(tx, ty, 1).visible(point(x, y, -30), 3));
        }
    }

    @Test void crossingTheJambKeepsTheWholeBatch() {
        var eye = new HullSight(0, -1.88f, -5);
        assertFalse(eye.visible(point(3.5f, -1.88f, 1.5f), 3));
        assertTrue(eye.visible(box(3.5f, -1.88f, -1.37f, .01f, .35f), 3));
        assertTrue(eye.visible(box(3.5f, -1.88f, 1.5f, 1.6f, .01f), 3));
        assertTrue(new HullSight(3.5f, -1.88f, -1.49f).visible(point(3.5f, -1.88f, 1.5f), 3));
    }

    @Test void parkedTenderOnlyHidesFullyCoveredBatches() {
        var target = point(0, -1.88f, -16);
        var eye = new HullSight(.75f, -1.88f, 10);
        assertFalse(eye.visible(target, 3));
        assertTrue(eye.visible(box(0, -1.88f, -16, 1, .01f), 3));
        assertTrue(new HullSight(0, -.4f, 10).visible(target, 3));
        assertTrue(new HullSight(0, -1.88f, 6.5f).visible(target, 3));
    }

    @Test void bothNacellesAllowSightOverTheTop() {
        for (int side : new int[]{-1, 1}) {
            var target = point(-.45f * side, -1.88f, -16);
            assertFalse(new HullSight(2.32f * side, -1.88f, 10).visible(target, 3));
            assertTrue(new HullSight(2.32f * side, -.56f, 10).visible(target, 3));
        }
    }
}

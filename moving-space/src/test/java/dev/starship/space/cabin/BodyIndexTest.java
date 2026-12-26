package dev.starship.space.cabin;

import dev.starship.core.geometry.Box;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BodyIndexTest {
    private static Box body(double x, double z, double height) {
        return new Box(x - .4, 0, z - .4, x + .4, height, z + .4);
    }

    @Test void growingAndShrinkingAcrossLayersVisitsOnce() {
        var index = new BodyIndex<Integer>();
        var entry = index.track(1, body(3, -2, .9));
        for (double height : new double[]{1, 2, 2.1, 5, 4.1, 12, 1.95, .6}) {
            entry.move(body(8, -4, height));
            var found = new ArrayList<Integer>();
            var area = new Box(7, height - .1, -5, 9, height + .1, -3);
            index.visitUntil(area, found::add);
            assertEquals(List.of(1), found);
            assertEquals(0, index.visitUntil(body(0, 150, .5), x -> fail()));
        }
        entry.remove();
        assertEquals(0, index.visitUntil(body(8, -4, 1), x -> fail()));
        assertThrows(IllegalStateException.class, () -> entry.move(body(8, -4, 1)));
    }

    @Test void giantBodyDoesNotExpandOrdinaryNeighbourSearch() {
        var index = new BodyIndex<Integer>();
        for (int z = -128; z < 128; z++) for (int x = -128; x < 128; x++)
            index.track(z * 256 + x, body(x * 4, z * 4, 1.8));
        index.track(Integer.MAX_VALUE, new Box(-50, 0, -50, 50, 100, 50));
        var ids = new ArrayList<Integer>();
        int examined = index.visitUntil(body(0, 0, 1), id -> { ids.add(id); return false; });
        assertEquals(List.of(0, Integer.MAX_VALUE), ids);
        assertEquals(5, examined);
        assertEquals(-1, index.visitUntil(body(0, 0, 1), id -> true));
    }

    @Test void mixedSizesDoNotMissCellsAtNegativeEdges() {
        var index = new BodyIndex<Integer>();
        var random = new Random(509);
        var all = new ArrayList<Box>();
        for (int i = 0; i < 8192; i++) {
            double x = random.nextDouble(-128, 128), z = random.nextDouble(-128, 128);
            double r = random.nextDouble(.05, 5);
            var box = new Box(x - r, 0, z - r, x + r, r, z + r);
            all.add(box);
            index.track(i, box);
        }
        for (int j = 0; j < 200; j++) {
            var query = body(random.nextDouble(-128, 128), random.nextDouble(-128, 128), 1);
            var expected = new HashSet<Integer>();
            for (int i = 0; i < all.size(); i++) if (all.get(i).intersects(query)) expected.add(i);
            var result = new HashSet<Integer>();
            index.visitUntil(query, i -> { assertTrue(result.add(i)); return false; });
            assertEquals(expected, result);
        }
    }
}

package dev.starship.space.cabin;

import dev.starship.core.geometry.Box;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CargoIndexTest {
    private final CargoIndex<Integer> index = new CargoIndex<>();

    private static Box box(double x, double y, double z, double half) {
        return new Box(x - half, y - half, z - half, x + half, y + half, z + half);
    }

    private Set<Integer> hits(Box bounds) {
        var result = new HashSet<Integer>();
        index.visit(bounds, id -> assertTrue(result.add(id), "duplicate id " + id));
        return result;
    }

    @Test void queriesAcrossEdgesAndSwappedEntries() {
        var a = index.track(1, box(-4.01, .6, .01, .25));
        var b = index.track(2, box(-4.3, .6, .02, 1));
        var c = index.track(3, box(-4.5, .6, .01, .125));
        assertEquals(1, index.occupiedBins());
        assertEquals(Set.of(1, 2), hits(box(-3.96, .6, -.01, .1)));
        b.remove();
        c.move(box(-3.98, .6, .01, .125));
        assertEquals(Set.of(1, 3), hits(box(-3.96, .6, -.01, .1)));
        assertEquals(2, index.occupiedBins());
        c.remove();
        a.remove();
        a.remove();
        assertEquals(0, index.occupiedBins());
        assertThrows(IllegalStateException.class, () -> a.move(box(0, 0, 0, .125)));
    }

    @Test void limitStopsPredicatesAcrossMultipleBuckets() {
        for (int i = 0; i < 100; i++) index.track(i, box(i, 0, 0, .3));
        for (int extent : new int[]{10, 2000}) {
            var seen = new HashSet<Integer>();
            int count = index.visitUntil(box(7, 0, 0, extent), id -> {
                seen.add(id);
                return seen.size() == 3;
            });
            assertEquals(-1, count);
            assertEquals(3, seen.size());
        }
    }

    @Test void boundariesAndOversizedInputs() {
        index.track(1, box(1, 0, 0, 1));
        assertTrue(hits(box(-1, 0, 0, 1)).isEmpty());
        assertEquals(Set.of(1), hits(box(-.99999, 0, 0, 1)));
        assertThrows(IllegalArgumentException.class, () -> index.track(2, box(0, 0, 0, 1.5)));
        assertEquals(Set.of(1), hits(box(0, 0, 0, 1e12)));
    }

    @Test void shuffledMovingDropsMatchExhaustiveReference() {
        var rng = new Random(98254);
        var bounds = new ArrayList<Box>();
        var entries = new ArrayList<CargoIndex<Integer>.Entry>();
        for (int i = 0; i < 2_000; i++) {
            var box = randomDrop(rng);
            entries.add(index.track(i, box));
            bounds.add(box);
        }
        for (int i = 0; i < 400; i++) {
            for (int j = 0; j < 24; j++) {
                int id = rng.nextInt(entries.size());
                var drop = randomDrop(rng);
                bounds.set(id, drop);
                entries.get(id).move(drop);
            }
            var query = randomDrop(rng);
            var expected = new HashSet<Integer>();
            for (int k = 0; k < bounds.size(); k++)
                if (bounds.get(k).intersects(query)) expected.add(k);
            assertEquals(expected, hits(query));
        }
    }

    private static Box randomDrop(Random rng) {
        return box(rng.nextDouble(-15.5, 15.5), rng.nextDouble(8), rng.nextDouble(-32.5, 32),
                rng.nextDouble(.01, 1));
    }

    @Test void localQueryDoesNotWalkTheFleet() {
        for (int i = 0; i < 16_384; i++)
            index.track(i, box((i % 128 - 64) * 4, 1, (i / 128 - 64) * 4, .125));
        var results = new ArrayList<Integer>();
        int examined = index.visit(box(0, 1, 0, .5), results::add);
        assertEquals(4, examined);
        assertEquals(java.util.List.of(8256), results);
        assertEquals(16_384, index.occupiedBins());
    }
}

package dev.starship.client;

import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class QuadRangesTest {
    @Test void checkAllSlotsIncludingGapsAndLast() {
        var rng = new Random(91254);
        for (int pass = 0; pass < 48; pass++) {
            var index = new QuadRanges();
            int[] size = new int[4096];
            int end = 0;
            for (int i = 0; i < size.length; i++) {
                size[i] = rng.nextInt(5) == 0 ? rng.nextInt(1, 51) : 0;
                index.append(i, end += size[i]);
            }
            assertEquals(end, index.total());
            for (int i = size.length - 1; i >= 0; i--) {
                assertEquals(end -= size[i], index.match(i, size[i]));
                assertEquals(-1, index.match(i, size[i] + 1));
                if (size[i] > 0) assertEquals(-1, index.match(i, 0));
            }
        }
    }

    @Test void densePageAndInvalidRanges() {
        var index = new QuadRanges();
        assertEquals(0, index.match(0, 0));
        assertEquals(-1, index.match(0, 1));
        for (int i = 0; i < 4096; i++) index.append(i, 20 * (i + 1));
        assertEquals(4095 * 20, index.match(4095, 20));
        assertEquals(-1, index.match(4096, 0));
        assertEquals(-1, index.match(-1, 1));
        assertThrows(IllegalArgumentException.class, () -> index.append(4095, 81921));
        assertThrows(IllegalArgumentException.class, () -> index.append(4096, 81921));
    }
}

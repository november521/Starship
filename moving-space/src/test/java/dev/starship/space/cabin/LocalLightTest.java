package dev.starship.space.cabin;

import dev.starship.core.geometry.Cell;
import java.util.BitSet;
import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LocalLightTest {
    @Test void anOpaqueEmitterLightsBothSidesAndRemovalDoesNotLeaveGhostLight() {
        var light = new LocalLight(SpaceSize.HANGAR);
        var origin = new Cell(0, 2, 15);
        light.set(origin, true, 15);
        var seen = new BitSet();
        light.settle(i -> {
            assertFalse(seen.get(i));
            seen.set(i);
        });
        assertEquals(14, light.get(0, 2, 16));
        assertEquals(8, light.get(2, 4, 12));
        assertEquals(0, light.get(0, 2, 30));
        assertTrue(light.opaque(0, 2, 15));
        light.settle(i -> fail("No changes expected"));
        light.set(origin, false, 0);
        light.settle(i -> {});
        for (int i = 0; i < SpaceSize.HANGAR.volume(); i++) {
            var c = SpaceSize.HANGAR.cell(i);
            assertEquals(0, light.get(c.x(), c.y(), c.z()));
        }
    }

    @Test void incrementalChangesMatchFreshLightingAcrossASectionSeam() {
        var size = new SpaceSize(17, 18, 4);
        var incremental = new LocalLight(size);
        var random = new Random(9381);
        int[] cells = new int[size.volume()];
        for (int batch = 0; batch < 80; batch++) {
            for (int k = 0; k < 52; k++) {
                int i = random.nextInt(cells.length);
                int state = cells[i] = switch (random.nextInt(5)) {
                    case 0 -> 31;
                    case 1, 2 -> 16;
                    case 3 -> 10;
                    default -> 0;
                };
                incremental.set(size.cell(i), state >= 16, state & 15);
            }
            incremental.settle(i -> {});
            var fresh = new LocalLight(size);
            for (int i = 0; i < cells.length; i++) fresh.set(size.cell(i), cells[i] >= 16, cells[i] & 15);
            fresh.settle(i -> {});
            for (int i = 0; i < cells.length; i++) {
                var c = size.cell(i);
                assertEquals(fresh.get(c.x(), c.y(), c.z()), incremental.get(c.x(), c.y(), c.z()));
            }
        }
    }

    @Test void distantLightsUseOnlyNearbyPagesAndReleaseThemWhenRemoved() {
        var size = new SpaceSize(511, 1024, 128);
        var light = new LocalLight(size);
        assertEquals(0, light.allocated());
        var last = new Cell(size.maxX(), size.height() - 1, size.maxZ());
        light.set(last, true, 15);
        int[] seen = {0};
        light.settle(i -> {
            var cell = size.cell(i);
            int distance = last.x() - cell.x() + last.z() - cell.z() + last.y() - cell.y();
            assertEquals(15 - distance, light.get(cell.x(), cell.y(), cell.z()));
            seen[0]++;
        });
        assertEquals(680, seen[0]); // C(17,3), one octant with distance at most 14
        assertEquals(1, light.allocated());
        light.set(last, false, 0);
        light.settle(i -> seen[0]--);
        assertEquals(0, seen[0]);
        assertEquals(0, light.allocated());
    }

    @Test void closingAFullWallBlocksAStationarySource() {
        var light = new LocalLight(SpaceSize.CABIN);
        light.set(new Cell(0, 1, -2), false, 14);
        light.settle(i -> {});
        assertEquals(11, light.get(0, 1, 1));
        for (int x = -3; x <= 3; x++) for (int y = 0; y < 3; y++) light.set(new Cell(x, y, 0), true, 0);
        light.settle(i -> {});
        assertEquals(0, light.get(0, 1, 1));
        light.set(new Cell(0, 1, 0), false, 0);
        light.settle(i -> {});
        assertEquals(11, light.get(0, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> light.set(new Cell(0, 1, 0), false, -1));
    }
}

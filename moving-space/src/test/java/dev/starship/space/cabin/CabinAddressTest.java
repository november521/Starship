package dev.starship.space.cabin;

import dev.starship.core.geometry.Point;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CabinAddressTest {
    @Test void reservedBandAndPackedCoordinatesNeverIntersectTerrain() {
        for (int slot : new int[]{0, 1, 999, 1000, 999_999}) {
            var a = new CabinAddress(slot);
            assertTrue(a.x() > 30_000_000 && a.x() + 16 < 1 << 25);
            assertTrue(a.chunkX() < 1 << 21 && a.chunkZ() < 1 << 21);
            for (int x = -2; x <= 2; x++)
                for (int z = -2; z <= 2; z++)
                    assertTrue(CabinAddress.reserved(a.chunkX() + x, a.chunkZ() + z));
            assertFalse(CabinAddress.reserved(30_000_000 >> 4, a.chunkZ()));
            for (int i = 0; i < Deck.WIDTH * Deck.LENGTH * Deck.HEIGHT; ++i) {
                var c = Deck.cell(i);
                int x = a.x() + c.x(), y = CabinAddress.FLOOR + c.y(), z = a.z() + c.z();
                assertEquals(c, a.cell(x, y, z));
                assertEquals(new Point(c.x(), c.y(), c.z() + .5), a.local(x + .5, y, z + .5));
                assertEquals(a.chunkX(), x >> 4);
                assertEquals(a.chunkZ(), z >> 4);
            }
        }
        assertThrows(IllegalArgumentException.class, () -> new CabinAddress(-1));
        assertThrows(IllegalArgumentException.class, () -> new CabinAddress(CabinAddress.CAPACITY));
    }

    @Test void contactsPreserveTheFacingOfWallsAndSlabs() {
        var d = new Deck();
        var p = new Point(0, 1.62, .5);
        assertEquals(4, d.ray(p, 0, 0, 5).contact().z(), 1e-8);
        assertEquals(-3.5, d.ray(p, 90, 0, 5).contact().x(), 1e-8);
        assertEquals(3, d.ray(p, 0, -90, 5).contact().y(), 1e-8);
        d.set(d.ray(p, 0, 90, 5).adjacent(), .5);
        assertEquals(.5, d.ray(p, 0, 90, 5).contact().y(), 1e-8);
    }
}

package dev.starship.space.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SpaceSizeTest {
    @Test void indicesAreReversibleAndLegacyNumbersAreStable() {
        for (var space : List.of(SpaceSize.CABIN, SpaceSize.HANGAR, new SpaceSize(17, 18, 19))) {
            for (int i = 0; i < space.volume(); i++) {
                var c = space.cell(i);
                assertTrue(space.contains(c));
                assertEquals(i, space.index(c));
                if (space == SpaceSize.CABIN) assertEquals((c.y() * 8 + c.z() + 4) * 7 + c.x() + 3, i);
            }
            assertThrows(IllegalArgumentException.class, () -> space.cell(space.volume()));
            assertThrows(IllegalArgumentException.class, () -> space.index(new Cell(space.minX() - 1, 0, 0)));
        }
        assertThrows(IllegalArgumentException.class, () -> new SpaceSize(4, 4, 4));
        assertThrows(IllegalArgumentException.class, () -> new SpaceSize(3, 5, 4));
        assertThrows(IllegalArgumentException.class, () -> new SpaceSize(4095, 4096, 512));
    }

    @Test void emptyAndUniformPagesDoNotRetainDenseStorage() {
        var size = new SpaceSize(511, 1024, 128);
        var deck = new Deck(size);
        assertEquals(66_977_792, size.volume());
        assertEquals(0, deck.allocatedPages());
        assertEquals(16_384, deck.pageSlots());
        for (int y = 0; y < 16; y++) for (int z = -512; z < -496; z++)
            for (int x = -255; x < -239; x++) deck.set(new Cell(x, y, z), CellShape.FULL);
        assertEquals(1, deck.activePages());
        assertEquals(0, deck.allocatedPages());
        var c = new Cell(-245, 12, -501);
        assertSame(CellShape.FULL, deck.shape(c));
        deck.set(c, CellShape.EMPTY);
        assertEquals(1, deck.allocatedPages());
        assertSame(CellShape.EMPTY, deck.shape(c));
        assertSame(CellShape.FULL, deck.shape(new Cell(-246, 12, -501)));
        deck.set(c, CellShape.FULL);
        assertEquals(0, deck.allocatedPages());
        for (int y = 0; y < 16; y++) for (int z = -512; z < -496; z++)
            for (int x = -255; x < -239; x++) deck.set(new Cell(x, y, z), CellShape.EMPTY);
        assertEquals(0, deck.activePages());
        assertEquals(0, deck.allocatedPages());
    }

    @Test void farEditsDoNotChangeLocalMotionOrRayAtSectionJoins() {
        var a = new Deck(SpaceSize.HANGAR);
        var b = new Deck(new SpaceSize(511, 1024, 128));
        var random = new Random(711);
        for (int i = 0; i < 5000; i++)
            b.set(new Cell(90 + random.nextInt(150), random.nextInt(100), random.nextInt(1024) - 512),
                    i % 2 == 0 ? CellShape.FULL : CellShape.prism(0, 1.5));
        for (var d : List.of(a, b)) {
            var start = new Point(0, 0, -29.5);
            var w = new Walker(start);
            for (int i = 0; i < 205; i++) w.step(d, Walker.FORWARD | Walker.SPRINT, 0);
            assertTrue(w.feet().z() > 26 && w.feet().z() < 31);
            assertTrue(w.supported());
            d.set(new Cell(1, 0, 16), CellShape.prism(0, 1.5));
            assertFalse(d.fits(new Point(1, 1.2, 16.5)));
            assertEquals(new Cell(1, 0, 16), d.ray(new Point(1, 1.2, 15), 0, 0, 4).block());
        }
    }

    @Test void overhangCanComeFromAnAdjacentPageAndBeRemoved() {
        var deck = new Deck(new SpaceSize(31, 32, 32));
        var cell = new Cell(0, 15, -1);
        var boxes = List.of(new Box(.8, .9, .8, 1.3, 1.45, 1.4));
        var shape = new CellShape(boxes, boxes);
        deck.set(cell, shape);
        Point p = new Point(.75, 16.1, .15);
        assertFalse(deck.fits(p));
        assertEquals(cell, deck.ray(new Point(.7, 16.1, 1.5), 180, 0, 4).block());
        assertEquals(.96, deck.cameraDistance(new Point(.7, 16.1, 1.5), 0, 0, 4), 1e-7);
        deck.set(cell, CellShape.EMPTY);
        assertTrue(deck.fits(p));
        assertNull(deck.ray(new Point(.7, 16.1, 1.5), 180, 0, 4));
        assertEquals(0, deck.activePages());
    }

    @Test void randomizedPageUpdatesAgreeWithReferenceGrid() {
        var size = new SpaceSize(33, 66, 19);
        var deck = new Deck(size);
        var shapes = new CellShape[]{CellShape.EMPTY, CellShape.FULL, CellShape.prism(.5, 1), CellShape.prism(0, 1.5)};
        var reference = new CellShape[size.volume()];
        java.util.Arrays.fill(reference, CellShape.EMPTY);
        var random = new Random(2);
        for (int i = 0; i < 150_000; i++) {
            int index = random.nextInt(reference.length);
            var c = size.cell(index);
            assertSame(reference[index], deck.shape(c));
            deck.set(c, reference[index] = shapes[random.nextInt(shapes.length)]);
        }
        for (int i = 0; i < reference.length; i++) {
            assertSame(reference[i], deck.shape(size.cell(i)));
            deck.set(size.cell(i), CellShape.EMPTY);
        }
        assertEquals(0, deck.activePages());
    }
}

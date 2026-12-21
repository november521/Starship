package dev.starship.space.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PendingBreaksTest {
    private final Deck deck = new Deck();
    private final PendingBreaks pending = new PendingBreaks();
    private final Cell first = new Cell(0, 1, 0);
    private final Cell second = new Cell(0, 1, 1);
    private final Point eye = new Point(0, 1.6, -1.5);

    @Test void aimingAdvancesImmediatelyWithoutOpeningCollisionOrChangingServerRays() {
        deck.set(first, 1);
        deck.set(second, 1);
        assertTrue(pending.begin(first, 10, 1, 2, 40));
        assertEquals(second, deck.ray(eye, 0, 0, 4, pending).block());
        assertEquals(first, deck.ray(eye, 0, 0, 4).block());
        assertFalse(deck.fits(new Point(0, 0, .5)));
        assertTrue(pending.changed(first));
        assertEquals(first, deck.ray(eye, 0, 0, 4, pending).block());
    }

    @Test void ignoredShapesDoNotLeakThroughTheirNeighbourOrHideTheHull() {
        var overhang = new Box(.1, 0, -.3, .9, .8, .6);
        deck.set(first, new CellShape(List.of(), List.of(overhang)));
        assertEquals(first, deck.ray(eye, 0, 0, 6).block());
        assertTrue(pending.begin(first, 1, 1, 1, 1));
        assertEquals(new Cell(0, 1, 4), deck.ray(eye, 0, 0, 6, pending).block());
    }

    @Test void staleVetoCannotUndoANewerBreakOfTheSameCell() {
        assertTrue(pending.begin(first, 40, 1, 1, 0));
        assertFalse(pending.begin(first, 41, 1, 1, 1));
        assertEquals(first, pending.reject(40));
        assertTrue(pending.begin(first, 42, 1, 1, 2));
        assertNull(pending.reject(40));
        assertTrue(pending.hidden(first));
        assertTrue(pending.changed(first));
        assertFalse(pending.changed(first));
        assertFalse(pending.any());
    }

    @Test void expiredAcksAndDeparturesAlwaysRestoreVisibility() {
        var restored = new ArrayList<Cell>();
        int t = Integer.MAX_VALUE - 5;
        assertTrue(pending.begin(first, 1, 8, 4, t));
        assertTrue(pending.begin(second, 2, 8, 4, t + 3));
        pending.expire(8, 4, t + 19, restored::add);
        assertTrue(restored.isEmpty());
        pending.expire(8, 4, t + 20, restored::add);
        assertEquals(List.of(first), restored);
        pending.expire(8, 5, t + 20, restored::add);
        assertEquals(List.of(first, second), restored);
        assertTrue(pending.begin(first, 3, 8, 5, 30));
        pending.expire(9, 5, 31, restored::add);
        assertFalse(pending.any());
        assertEquals(3, restored.size());
    }

    @Test void rapidBreaksStayBoundedAndRejectionIsPerClick() {
        for (int i = 0; i < 16; i++)
            assertTrue(pending.begin(new Cell(i, 1, 1), i + 1, 1, 2, i));
        assertFalse(pending.begin(first, 17, 1, 2, 16));
        assertEquals(second, pending.reject(1));
        assertTrue(pending.begin(first, 17, 1, 2, 16));
        assertTrue(pending.hidden(new Cell(2, 1, 1)));
    }
}

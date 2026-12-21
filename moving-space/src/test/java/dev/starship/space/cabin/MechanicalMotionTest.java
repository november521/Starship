package dev.starship.space.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MechanicalMotionTest {
    private final Deck deck = new Deck();
    private static final double EPS = 1e-7;

    @Test void movingFaceCanLeaveTheSweepWithoutRemovingTheWallBehindIt() {
        var body = Walker.item(new Point(0, .9375, .5));
        var face = new Cell(-1, 0, 0);
        deck.set(face, 1);
        deck.set(new Cell(-2, 0, 0), 1);
        Deck.ContactShape retract = (x, y, z, cached) -> x == -1 ? CellShape.EMPTY : cached;
        assertEquals(-.5, body.displace(deck, -1, 0, 0, .5, 1, retract), EPS);
        assertEquals(-.5, body.displace(deck, -1, 0, 0, .5, 2, retract), EPS);
        assertEquals(-.375, body.displace(deck, -1, 0, 0, .5, 3, retract), EPS);
        assertEquals(CellShape.FULL, deck.shape(face));
    }

    @Test void slimeReplacesOnlyTheTravelComponentAndRespectsObstructions() {
        var body = new Walker(new Point(0, 0, .5));
        body.step(deck, Walker.FORWARD, 0);
        var forward = body.state().vz();
        body.launch(1, 0, 0);
        assertEquals(forward, body.state().vz(), EPS);
        assertEquals(1, body.state().vx());
        body.launch(0, 1, 0);
        assertFalse(body.supported());
        body.step(deck, 0, 0);
        assertEquals(1, body.feet().x(), EPS);
        assertEquals(1, body.feet().y(), EPS);
        body.step(deck, 0, 0);
        assertEquals(1.2, body.feet().y(), EPS);
        assertTrue(body.fits(deck));
    }

    @Test void twoSimultaneousHeadsCannotDoublePushAlongTheSameAxis() {
        var person = new Walker(new Point(0, 0, .5));
        assertEquals(.51, person.displace(deck, 1, 0, 0, .51, 80), EPS);
        assertEquals(0, person.displace(deck, 1, 0, 0, .51, 80), EPS);
        assertEquals(.35, person.displace(deck, 0, 0, 1, .35, 80), EPS);
        assertEquals(.51, person.displace(deck, 1, 0, 0, .51, 81), EPS);
        assertEquals(1.02, person.feet().x(), EPS);
        assertEquals(.85, person.feet().z(), EPS);
        assertEquals(0, person.state().vx());
        assertTrue(person.supported());
    }

    @Test void doesNotMoveThroughStationaryWallsOrOverAStep() {
        var person = new Walker(new Point(0, 0, .5));
        deck.set(new Cell(-1, 0, 0), .5);
        assertFalse(person.clearance(deck, -1, 0, 0, .55));
        assertTrue(person.clearance(deck, -1, 0, 0, .19));
        assertEquals(0, person.feet().x());
        assertEquals(-.2, person.displace(deck, -1, 0, 0, .51, 30), EPS);
        assertEquals(0, person.feet().y());
        assertTrue(person.fits(deck));
    }

    @Test void realBodyDimensionsAndCeilingApply() {
        var item = Walker.item(new Point(1, 2.45, .5));
        assertEquals(.3, item.displace(deck, 0, 1, 0, .5, 1), EPS);
        assertEquals(2.75, item.feet().y(), EPS);
        assertFalse(item.supported());
        assertFalse(item.clearance(deck, 0, 1, 0, .02));
        assertTrue(item.fits(deck));
        assertThrows(IllegalArgumentException.class, () -> item.displace(deck, 1, 0, 1, .1, 1));
        assertThrows(IllegalArgumentException.class, () -> item.displace(deck, 0, 1, 0, Double.NaN, 1));
    }
}

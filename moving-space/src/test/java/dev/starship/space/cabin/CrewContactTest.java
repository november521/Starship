package dev.starship.space.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CrewContactTest {
    private static final double EPS = 1e-8;
    private final Deck deck = new Deck();

    private Walker at(double x, double z) {
        var body = new Walker(new Point(x, 0, z));
        body.step(deck, 0, 0);
        return body;
    }

    @Test void pushIsOppositeAndNeverDirectlyRepositionsEitherBody() {
        var a = at(0, 0);
        var b = at(.36, -.24);
        a.pushApart(b);
        assertEquals(new Point(0, 0, 0), a.feet());
        assertEquals(new Point(.36, 0, -.24), b.feet());
        assertEquals(.03, b.state().vx(), EPS);
        assertEquals(-.02, b.state().vz(), EPS);
        assertEquals(-b.state().vx(), a.state().vx(), EPS);
        assertEquals(-b.state().vz(), a.state().vz(), EPS);
        for (int i = 0; i < 25; i++) {
            a.step(deck, 0, 0);
            b.step(deck, 0, 0);
            a.pushApart(b);
        }
        assertFalse(a.overlaps(b));
        assertEquals(.36, a.feet().x() + b.feet().x(), EPS);
        assertEquals(-.24, a.feet().z() + b.feet().z(), EPS);
        assertEquals(0, a.state().vx());
        assertEquals(0, b.state().vz());
    }

    @Test void noPressureThroughFloorsOrAtFaceContactOrOnLooseCargo() {
        var a = at(0, 0);
        var b = at(.3, 0);
        assertFalse(a.overlaps(a));
        assertFalse(a.overlaps(at(.6, 0)));
        assertFalse(a.overlaps(at(0, -.6)));
        assertFalse(a.overlaps(Walker.item(new Point(.25, 0, .1))));
        var upper = new Walker(new Point(.2, 1.6, 0));
        assertTrue(b.overlaps(upper));
        b.step(deck, Walker.SNEAK, 0);
        assertFalse(b.overlaps(upper));
        b.pushApart(upper);
        a.pushApart(at(.004, 0));
        assertEquals(0, a.state().vx());
        assertEquals(0, b.state().vx());
        assertEquals(0, upper.state().vx());
    }

    @Test void boxedInPassengerCannotBePushedThroughWall() {
        deck.set(new Cell(1, 0, 0), 1);
        var a = at(-.32, .5);
        var b = at(.2, .5);
        for (int i = 0; i < 60; i++) {
            a.pushApart(b);
            a.step(deck, Walker.LEFT, 0);
            b.step(deck, 0, 0);
            assertTrue(a.fits(deck) && b.fits(deck));
            assertEquals(.2, b.feet().x(), EPS);
        }
    }

    @Test void aCrouchedPassengerKeepsFootingAtAHatch() {
        var ramp = new Gangway(SpaceSize.CABIN);
        var open = new Deck(SpaceSize.CABIN, ramp);
        var a = at(0, ramp.edge() + .4);
        var b = at(0, ramp.edge() + .01);
        a.pushApart(b);
        b.step(open, Walker.SNEAK, 0);
        assertTrue(b.supported() && b.crouching());
        assertEquals(ramp.edge(), b.feet().z(), EPS);
    }

    @Test void repeatedPushesAreSymmetricAndBounded() {
        var random = new Random(106);
        for (int i = 0; i < 1000; i++) {
            var a = at(0, 0);
            var b = at(.59 * random.nextDouble(), .59 * random.nextDouble());
            var c = at(b.feet().x(), b.feet().z());
            var d = at(0, 0);
            for (int j = 0; j < 32; j++) {
                a.pushApart(b);
                c.pushApart(d);
            }
            assertEquals(a.state(), d.state());
            assertEquals(b.state(), c.state());
            assertTrue(Math.abs(a.state().vx()) <= .701 && Math.abs(a.state().vz()) <= .701);
            assertEquals(0, a.state().vx() + b.state().vx(), EPS);
            assertEquals(0, a.state().vz() + b.state().vz(), EPS);
        }
    }

    @Test void aCrowdCannotDriveAnyoneOutsideTheCabin() {
        var crowd = new Walker[8];
        for (int i = 0; i < crowd.length; i++) crowd[i] = at(2.8 + i * .05, .5);
        for (int tick = 0; tick < 100; tick++) {
            for (int i = 0; i < crowd.length; i++) {
                for (int j = i + 1; j < crowd.length; j++) crowd[i].pushApart(crowd[j]);
            }
            for (var body : crowd) {
                body.step(deck, Walker.LEFT | Walker.JUMP, 0);
                assertTrue(body.fits(deck));
                assertTrue(Math.abs(body.state().vx()) < 1);
            }
        }
    }

    @Test void bufferedInputDoesNotDuplicateAnImpulseAndReplaysOnTheClient() {
        var body = at(0, 0);
        var b = at(.49, 0);
        var inputs = new MotionInbox();
        var client = new MotionPrediction(0, body.state());
        inputs.offer(1, 0, 0);
        assertTrue(inputs.advance(body, deck));
        body.pushApart(b);
        var pushed = body.state();
        assertFalse(inputs.advance(body, deck));
        assertFalse(inputs.advance(body, deck));
        assertEquals(pushed, body.state());
        client.predict(deck, 0, 0);
        client.predict(deck, Walker.FORWARD, 0);
        client.reconcile(deck, 1, pushed);
        inputs.offer(2, Walker.FORWARD, 0);
        assertTrue(inputs.advance(body, deck));
        assertEquals(body.state(), client.state());
    }
}

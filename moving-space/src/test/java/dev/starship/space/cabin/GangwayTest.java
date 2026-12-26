package dev.starship.space.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GangwayTest {
    private final Gangway ramp = new Gangway(SpaceSize.CABIN);
    private final Deck deck = new Deck(SpaceSize.CABIN, ramp);

    @Test void doorIsTraversableBothWaysWithoutMovingToTheCentre() {
        var at = new Point(.4, 0, -4.39);
        var body = ramp.enter(deck, new Point(.4, 0, -4.6), at, false, false);
        assertNotNull(body);
        assertEquals(at, body.feet());
        assertTrue(body.fits(deck));
        assertTrue(body.supported());
        for (int i = 0; i < 8; i++) body.step(deck, Walker.FORWARD, 0);
        assertTrue(body.feet().z() > -3.0);
        for (int i = 0; i < 30; i++) body.step(deck, Walker.BACK, 0);
        assertTrue(ramp.outside(body.feet()));
        assertTrue(body.fits(deck));
        assertNull(ramp.enter(deck, at, body.feet(), false, false));
    }

    @Test void touchingAFaceOrCrossingTheWrongWayDoesNotBoard() {
        var here = new Point(0, 0, -4.4);
        assertNull(ramp.enter(deck, here, here, false, false));
        assertNull(ramp.enter(deck, new Point(0, 0, -4.2), here, false, false));
        assertNull(ramp.enter(deck, new Point(0, 0, -6), here, false, false));
        assertNull(ramp.enter(deck, new Point(0, 0, -4.7), new Point(0, .6, -4.4), false, false));
        assertNull(ramp.enter(deck, new Point(1.22, 0, -4.6), new Point(1.22, 0, -4.25), false, false));
        assertNull(ramp.enter(deck, new Point(0, 0, -4.6), new Point(0, 0, -4.51), false, false));
        assertNotNull(ramp.enter(deck, new Point(0, .25, -3.8), new Point(0, 0, -3.62), false, false));
    }

    @Test void blocksAndTheFrameRemainSolidAndCrouchingProtectsTheEdge() {
        var body = new Walker(new Point(0, 0, -4.2));
        for (int i = 0; i < 26; i++) body.step(deck, Walker.LEFT, 0);
        assertEquals(1.2, body.feet().x(), 1e-6);
        for (int i = 0; i < 26; i++) body.step(deck, Walker.SNEAK | Walker.BACK, 0);
        assertEquals(-4.5, body.feet().z(), 1e-6);
        assertFalse(ramp.outside(body.feet()));
        var side = new Walker(new Point(2, 0, -3.5));
        for (int i = 0; i < 8; i++) side.step(deck, Walker.BACK, 0);
        assertEquals(-3.7, side.feet().z(), 1e-7);
        deck.set(new Cell(0, 0, -4), 1);
        assertNull(ramp.enter(deck, new Point(0, 0, -4.52), new Point(0, 0, -4.16), false, false));
        var blocked = new Walker(new Point(0, 0, -4.4));
        for (int i = 0; i < 10; i++) blocked.step(deck, Walker.FORWARD, 0);
        assertEquals(-4.3, blocked.feet().z(), 1e-7);
    }

    @Test void sightAndThirdPersonPassThroughTheRealOpening() {
        var eye = new Point(0, 1.62, -3);
        assertNull(deck.ray(eye, 180, 0, 5));
        assertEquals(4, deck.cameraDistance(eye, 0, 0, 4), 1e-8);
        assertNotNull(deck.ray(new Point(2, 1, -3), 180, 0, 5));
        assertTrue(deck.cameraDistance(new Point(2, 1, -3), 0, 0, 4) < 1);
        deck.set(new Cell(0, 1, -4), 1);
        assertEquals(new Cell(0, 1, -4), deck.ray(new Point(0, 1.6, -4.3), 0, 0, 5).block());
    }

    @Test void releaseVelocityIncludesRotationOfTheFootContactAndLocalJump() {
        var from = new Pose(18, 15, 24, 179);
        var to = new Pose(18.2, 15.05, 24.1, -179);
        var body = new Walker(new Point(.2, 0, -4.34));
        body.step(deck, Walker.JUMP | Walker.BACK, 0);
        var v = Gangway.departure(from, to, body.state());
        assertEquals(.05 + body.state().vy(), v.y(), 1e-8);
        assertTrue(v.x() < .1, "the rear exit moves left when approaching 181 degrees");
        assertTrue(v.z() > .12);
        var still = new Pose(0, 0, 0, 0);
        assertEquals(body.state().vz(), Gangway.departure(still, still, body.state()).z(), 1e-8);
    }

    @Test void headingAndLargeCoordinatesDoNotChangeCrossingOrInteriorOccupancy() {
        var random = new Random(21);
        for (var size : new SpaceSize[]{SpaceSize.CABIN, SpaceSize.HANGAR}) {
            var gate = new Gangway(size);
            var floor = new Deck(size, gate);
            for (int i = 0; i < 2000; i++) {
                double angle = random.nextDouble(-360, 360);
                var a = new Pose(29_000_000, -40, 88, angle);
                var b = new Pose(29_000_000.07, -40, 87.9, angle + .7);
                double x = random.nextDouble(-gate.halfWidth() + .4, gate.halfWidth() - .4);
                var left = new Point(x, 0, gate.edge() - .08);
                var right = new Point(x, 0, gate.edge() + .1);
                var body = gate.enter(floor, a.local(a.world(left)), b.local(b.world(right)), false, true);
                assertNotNull(body);
                assertTrue(body.fits(floor));
                assertEquals(x, body.feet().x(), 1e-7);
                for (var panel : gate.panels()) assertFalse(panel.intersects(body.bounds()));
            }
        }
    }
}

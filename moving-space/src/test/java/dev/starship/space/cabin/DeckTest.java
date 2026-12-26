package dev.starship.space.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.space.motion.SpaceMotion;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DeckTest {
    private final Deck deck = new Deck();

    @Test void centresAndEdgesUseDifferentOrigins() {
        for (int i = 0; i < 168; i++) assertEquals(i, Deck.index(Deck.cell(i)));
        for (double x : new double[]{-3.1, -.500001, -.5, .49999, .5}) {
            var hit = deck.ray(new Point(x, 1.62, -1.4), 0, 90, 5);
            assertEquals(new Cell((int) Math.floor(x + .5), 0, -2), hit.adjacent());
            assertEquals(-1, hit.block().y());
        }
        assertThrows(IllegalArgumentException.class, () -> Deck.index(new Cell(4, 1, 0)));
        assertThrows(IllegalArgumentException.class, () -> deck.set(new Cell(0, 1, 0), Double.NaN));
    }

    @Test void nearestFaceWinsEvenInNegativeWorld() {
        deck.set(new Cell(0, 1, -1), 1);
        deck.set(new Cell(0, 1, 0), 1);
        for (double yaw : new double[]{45, 179.9, -180.1, 540}) {
            var pose = new Pose(-1254, 110, -2345, yaw);
            Point eye = pose.local(pose.world(new Point(-.3, 1.62, -3)));
            var hit = deck.ray(eye, 0, 0, 5);
            assertEquals(new Cell(0, 1, -1), hit.block());
            assertEquals(new Cell(0, 1, -2), hit.adjacent());
            assertNull(deck.ray(eye, 0, 0, 1));
        }
    }

    @Test void rayCanPassAboveHalfSlabOrHitItsTop() {
        deck.set(new Cell(0, 0, 0), .5);
        assertEquals(new Cell(0, -1, 1), deck.ray(new Point(0, 1.6, 0), 0, 45, 5).block());
        assertEquals(new Cell(0, 0, 0), deck.ray(new Point(0, 1.6, .5), 0, 90, 5).block());
        assertEquals(new Cell(0, 1, 0), deck.ray(new Point(0, 1.6, .5), 0, 90, 5).adjacent());
    }

    @Test void aTallFenceCannotBeJumpedThroughOrIgnoredByTheCamera() {
        var fence = new Cell(0, 0, 0);
        deck.set(fence, new CellShape(CellShape.prism(0, 1.5).solid(), CellShape.FULL.outline()));
        assertFalse(deck.fits(0, 1.1, .5, .3, 1.5));
        assertTrue(deck.fits(0, 1.5, .5, .3, 1.5));
        assertEquals(.2, deck.clip(Deck.Axis.Z, 0, 1.01, -.5, .3, 1.8, 1), 1e-8);
        assertEquals(.86, deck.cameraDistance(new Point(0, 1.27, -1), 180, 0, 4), 1e-8);
        assertNull(deck.ray(new Point(0, 1.27, -1), 0, 0, 2));
        deck.set(fence, CellShape.prism(0, 1.5));
        assertEquals(fence, deck.ray(new Point(0, 1.27, -1), 0, 0, 2).block());
        deck.set(fence, CellShape.EMPTY);
        assertTrue(deck.fits(0, 1.1, .5, .3, 1.5));
        assertNull(deck.ray(new Point(0, 1.27, -1), 0, 0, 2));
    }

    @Test void walkAcrossSlabAndDropWhenRemoved() {
        Cell c = new Cell(0, 0, 0);
        deck.set(c, .5);
        Walker w = new Walker(new Point(0, 0, -.39));
        w.step(deck, Walker.FORWARD, 0);
        assertEquals(.5, w.feet().y());
        assertTrue(w.supported());
        deck.set(c, 0);
        w.step(deck, 0, 0);
        assertFalse(w.supported());
        for (int i = 0; i < 12; i++) w.step(deck, 0, 0);
        assertEquals(0, w.feet().y());
        assertTrue(w.supported());
    }

    @Test void fullBlockNeedsJumpAndCannotCrossLowLintel() {
        deck.set(new Cell(0, 0, 0), 1);
        var walker = new Walker(new Point(0, 0, -.39));
        walker.step(deck, Walker.FORWARD, 0);
        assertEquals(-.3, walker.feet().z(), 1e-8); // Retain the distance up to the wall.
        for (int i = 0; i < 20; i++) walker.step(deck, i < 7 ? Walker.FORWARD | Walker.JUMP : 0, 0);
        assertEquals(1, walker.feet().y());
        assertTrue(walker.supported());
        deck.set(new Cell(0, 2, 1), 1);
        for (int i = 0; i < 10; i++) walker.step(deck, Walker.FORWARD, 0);
        assertEquals(.7, walker.feet().z(), 1e-8);
        assertTrue(deck.fits(walker.feet()));
    }

    @Test void tenJumpsStayInTheCabin() {
        deck.set(new Cell(0, 2, 1), 1);
        var w = new Walker(new Point(0, 0, 1.5));
        for (int j = 0; j < 10; j++) {
            w.step(deck, Walker.JUMP, 0);
            assertFalse(w.supported());
            assertEquals(.2, w.feet().y(), 1e-8);
            for (int i = 0; i < 20; i++) w.step(deck, 0, 0);
            assertTrue(w.supported());
        }
        for (int i = 0; i < 50; i++) w.step(deck, Walker.LEFT | Walker.FORWARD, 0);
        assertTrue(deck.fits(w.feet()));
    }

    @Test void carryAtSixtyMetresAndLineIncludingHalfTurn() {
        var start = new Pose(-800, 100, -240, 45);
        var feet = new Point(-2.6, 0, 3.25);
        for (var route : Route.values()) {
            Point world = start.world(feet);
            for (int t = 1; t <= route.ticks; t++) {
                var pose = route.at(start, t);
                world = new SpaceMotion(route.at(start, t - 1), pose).carry(world);
                var local = pose.local(world);
                assertEquals(feet.x(), local.x(), 1e-8);
                assertEquals(feet.z(), local.z(), 1e-8);
                assertEquals(feet.y(), local.y(), 1e-8);
            }
        }
        assertEquals(start, Route.ORBIT.at(start, 600));
        assertEquals(225, Route.LINE.at(start, 636).yaw());
        assertEquals(110, Route.LINE.at(start, 296).y());
    }
}

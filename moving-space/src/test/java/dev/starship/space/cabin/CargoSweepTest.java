package dev.starship.space.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CargoSweepTest {
    private static final double EPS = 1e-7;
    private final Gangway hatch = new Gangway(SpaceSize.CABIN);
    private final Deck deck = new Deck(SpaceSize.CABIN, hatch);

    @Test void doNotApplyGravityOrFrictionTwice() {
        var item = Walker.item(new Point(0, 1.5, .5));
        var velocity = new Point(.18, .07, -.28);
        assertEquals(velocity, item.moveCargo(deck, velocity));
        assertEquals(.18, item.feet().x(), EPS);
        assertEquals(1.57, item.feet().y(), EPS);
        assertEquals(.22, item.feet().z(), EPS);
    }

    @Test void fastCargoStopsAtThinWallAndSlidesAlongIt() {
        var item = Walker.item(new Point(0, .1, -2));
        deck.set(new Cell(0, 0, -1), 1);
        var out = item.moveCargo(deck, new Point(.21, -.2, 1.9));
        assertEquals(new Point(.21, 0, 0), out);
        assertEquals(-1.125, item.feet().z(), EPS);
        assertTrue(item.supported() && item.fits(deck));
    }

    @Test void orbFitsItsOwnFootprintAndFallsWhenSupportingSlabIsRemoved() {
        var cell = new Cell(0, 0, 0);
        deck.set(cell, .5);
        var orb = Walker.cargo(new Point(.72, 1.5, .5), .5, .5);
        var item = Walker.item(orb.feet());
        orb.moveCargo(deck, new Point(0, -2, 0));
        item.moveCargo(deck, new Point(0, -2, 0));
        assertEquals(.5, orb.feet().y(), EPS);
        assertEquals(0, item.feet().y(), EPS);
        deck.set(cell, 0);
        orb.moveCargo(deck, new Point(0, -.03, 0));
        assertFalse(orb.supported());
        assertEquals(.47, orb.feet().y(), EPS);
    }

    @Test void hatchIsOpenOnlyWithinTheAperture() {
        for (double x : new double[]{0, 1.375, 1.38, -2}) {
            var item = Walker.item(new Point(x, .2, -3.76));
            for (int i = 0; i < 4; i++) item.moveCargo(deck, new Point(0, -.04, -.22));
            assertEquals(Math.abs(x) <= 1.375, hatch.outside(item.feet()));
            if (Math.abs(x) > 1.375) assertEquals(-3.875, item.feet().z(), EPS);
        }
        var closed = new Deck();
        var item = Walker.item(new Point(0, .2, -3.8));
        item.moveCargo(closed, new Point(0, 0, -1));
        assertEquals(-3.875, item.feet().z(), EPS);
    }

    @Test void catchesOnlyAnInwardCrossingAtTheDoor() {
        var inside = new Point(0, .3, -4.4);
        var outside = new Point(.09, .4, -4.66);
        assertTrue(hatch.enters(outside, inside, .125, .25));
        assertFalse(hatch.enters(inside, outside, .125, .25));
        assertFalse(hatch.enters(inside, inside, .125, .25));
        assertFalse(hatch.enters(new Point(0, -.5, -4.51), inside, .125, .25));
        assertFalse(hatch.enters(new Point(1.8, 1, -4.51), inside, .125, .25));
        assertFalse(hatch.enters(new Point(0, 3, -4.51), inside, .125, .25));
    }

    @Test void fastAndLargeDropsKeepExitMomentumOnlyAcrossTheActualGate() {
        for (double width : new double[]{.25, .5, 2}) {
            var body = Walker.cargo(new Point(0, .3, -2.5), width, .5);
            var motion = new Point(0, 0, -6);
            assertEquals(motion, body.moveCargo(deck, motion));
            assertTrue(hatch.outside(body.feet()) && body.fits(deck));
            assertTrue(body.feet().z() >= deck.size().minZ() - Gangway.EXTRA);
            var wall = Walker.cargo(new Point(2.1, .3, -2.5), width, .5);
            assertEquals(0, wall.moveCargo(deck, motion).z(), EPS);
            assertFalse(hatch.outside(wall.feet()));
        }
    }

    @Test void restingContactRefreshesAfterAnEditWithoutAdvancingTime() {
        var support = new Cell(0, 0, 1);
        deck.set(support, .5);
        var body = Walker.item(new Point(0, 1, 1.5));
        body.moveCargo(deck, new Point(0, -1, 0));
        assertTrue(body.supported());
        assertTrue(body.onSupport(deck));
        deck.set(support, 0);
        assertFalse(body.onSupport(deck));
        assertEquals(.5, body.feet().y(), EPS);
    }

    @Test void movingHatchAddsItsOwnVelocityExactlyOnce() {
        var body = Walker.item(new Point(.5, .3, -4.4));
        body.moveCargo(deck, new Point(.02, -.04, -.25));
        var before = new Pose(40, 100, 50, 179);
        var after = new Pose(40.1, 100.3, 50, -179);
        var result = Gangway.departure(before, after, body.state());
        var a = before.world(body.feet());
        var b = after.world(new Point(.54, .22, -4.9));
        assertEquals(b.x() - a.x(), result.x(), EPS);
        assertEquals(.26, result.y(), EPS);
        assertEquals(b.z() - a.z(), result.z(), EPS);
    }
}

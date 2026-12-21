package dev.starship.space.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FluidMotionTest {
    private static final double EPS = 1e-7;
    private final Deck deck = new Deck(SpaceSize.HANGAR);
    private final Walker p = new Walker(new Point(0, 0, .5));

    @Test void waterChangesAccelerationAndDragWithoutMovingTheDeck() {
        deck.fluids((x, y, z, r, h) -> new FluidContact(1, false, 0, 0, 0));
        p.step(deck, Walker.FORWARD, 0);
        assertEquals(.5196, p.feet().z(), EPS);
        assertEquals(.0196 * .8, p.state().vz(), EPS);
        assertTrue(p.supported());
        p.step(deck, Walker.JUMP, 0);
        assertEquals(.04, p.feet().y(), EPS);
        assertFalse(p.supported());
        p.step(deck, Walker.SNEAK, 0);
        assertTrue(p.feet().y() < .04);
        deck.fluids(null);
        for (int i = 0; i < 30; i++) p.step(deck, 0, 0);
        assertTrue(p.supported());
        p.step(deck, Walker.JUMP, 0);
        assertEquals(.42, p.feet().y(), EPS);
    }

    @Test void flowDoesNotCrossWallsAndPredictionReplaysTheSameStroke() {
        deck.set(new Cell(1, 0, 0), 1);
        deck.fluids((x, y, z, r, h) -> new FluidContact(.8, false, .014, 0, 0));
        var start = p.state();
        for (int i = 0; i < 20; i++) p.step(deck, 0, 37);
        var end = p.state();
        assertEquals(.2, p.feet().x(), EPS);
        assertEquals(0, end.vx());
        assertTrue(p.fits(deck));
        p.restore(start);
        for (int i = 0; i < 20; i++) p.step(deck, 0, -90);
        assertEquals(end, p.state());
    }

    @Test void shallowWaterAllowsTakeoffAndSubmergedBodyCanSurface() {
        deck.fluids((x, y, z, r, h) -> y < .3 ? new FluidContact(.3 - y, false, 0, 0, 0) : null);
        p.step(deck, Walker.JUMP, 0);
        assertEquals(.42, p.feet().y(), EPS);
        deck.fluids((x, y, z, r, h) -> y < 3 ? new FluidContact(3 - y, false, 0, 0, 0) : null);
        // Holding jump bobs across the water line. Measure the whole cycle and
        // require the eyes to stay above the surface after the first ascent.
        double peak = 0;
        for (int i = 0; i < 120; i++) {
            p.step(deck, Walker.JUMP, 0);
            peak = Math.max(peak, p.feet().y());
            if (i >= 10) assertTrue(p.feet().y() + 1.62 > 3, "resubmerged at " + i);
        }
        assertTrue(peak >= 3 && peak < 3.6);
        assertThrows(IllegalArgumentException.class, () -> new FluidContact(0, true, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new FluidContact(1, false, 0, Double.NaN, 0));
    }
}

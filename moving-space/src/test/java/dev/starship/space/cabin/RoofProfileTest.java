package dev.starship.space.cabin;

import dev.starship.core.geometry.Box;
import java.util.Random;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RoofProfileTest {
    private static final double SKY = Double.NEGATIVE_INFINITY;
    private static final Box HULL = new Box(-4, -6, -3, 6, 40, 5);

    @Test void signedLocalCoordinatesAndHighestHitRegardlessOfOrder() {
        var floor = new Box(-2, -6, -2, 1, -5.75, 2);
        var bridge = new Box(-1, 12, -.5, 1.5, 36.75, .5);
        var roof = new RoofProfile(HULL, Stream.of(bridge, floor));
        assertEquals(-5.75, roof.height(-2, -1));
        assertEquals(36.75, roof.height(-1, -.5));
        assertEquals(36.75, roof.height(.25, 0));
        assertEquals(-5.75, roof.height(-.5, .5));
        assertEquals(SKY, roof.height(1.5, -.25));
        assertEquals(SKY, roof.height(0, 6));
        assertEquals(SKY, roof.height(-2.01, 0));
        assertEquals(SKY, roof.height(-1000, -1000));
        assertThrows(IllegalArgumentException.class, () ->
                new RoofProfile(HULL, Stream.of(new Box(1, 0, 0, 8, 1, 2))));
        assertThrows(IllegalArgumentException.class, () ->
                new RoofProfile(new Box(1, 0, 0, 8, 64, 2), Stream.empty()));
    }

    @Test void oneBlockQuadCanCrossAThinFinThatNeitherEndNorCentreHits() {
        var roof = new RoofProfile(HULL, Stream.of(new Box(.25, 1, .25, .5, 3.25, .5)));
        var rot = new RoofProfile.Rotation();
        assertEquals(SKY, roof.height(.1, .375));
        assertEquals(SKY, roof.height(.6, .375));
        assertEquals(SKY, roof.height(-.4, .375));
        for (double d : new double[]{-.5, .5}) {
            assertEquals(3.25, roof.curtain(.1, .375, d, 0));
            assertEquals(3.25, roof.curtain(.375, .1, 0, d));
            assertEquals(3.25, roof.curtain(.1, .1, d * .7, d * .7));
            assertEquals(3.25, rot.sample(roof, 90, -.375, .1, 0, d));
        }
        assertEquals(SKY, roof.curtain(0, 0, .49, -.09));
        assertEquals(3.25, roof.curtain(.375, .375, Double.NaN, Double.NaN));
        assertEquals(SKY, roof.curtain(-20, 0, .5, 0));
    }

    @Test void crossesExactlyTheCellsOfAnIndependentSegmentBoxIntersection() {
        var boxes = new Box[]{
                new Box(.25, 2, .25, .5, 3.25, .5),
                new Box(-.5, -5, -.5, -.25, -3.75, .25),
                new Box(.5, 1, -.75, .75, 6, .25),
                new Box(-4, -1, -3, 6, 1, -2.75)};
        var roof = new RoofProfile(HULL, Stream.of(boxes));
        var random = new Random(117);
        for (int i = 0; i < 30000; i++) {
            double x = random.nextDouble(-1.1, 1.1);
            double z = random.nextDouble(-3.4, 1.2);
            double angle = random.nextDouble(Math.PI * 2);
            double hx = .5 * Math.cos(angle), hz = .5 * Math.sin(angle);
            double expected = SKY;
            for (var part : boxes) {
                double ax = (part.minX() - x) / hx, bx = (part.maxX() - x) / hx;
                double az = (part.minZ() - z) / hz, bz = (part.maxZ() - z) / hz;
                double lower = Math.max(-1, Math.max(Math.min(ax, bx), Math.min(az, bz)));
                double upper = Math.min(1, Math.min(Math.max(ax, bx), Math.max(az, bz)));
                if (lower < upper) expected = Math.max(expected, part.maxY());
            }
            assertEquals(expected, roof.curtain(x, z, hx, hz));
            assertEquals(expected, roof.curtain(x, z, -hx, -hz));
        }
    }
}

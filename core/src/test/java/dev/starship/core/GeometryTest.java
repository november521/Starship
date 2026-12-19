package dev.starship.core;

import dev.starship.core.design.DaylightSpec;
import dev.starship.core.design.FlightLimits;
import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GeometryTest {
    @Test void tenThousandWorldBorderRoundTripsAndBounds() {
        var random = new Random(83433);
        Box hull = DaylightSpec.INSTANCE.hull();
        for (int i = 0; i < 10_000; i++) {
            Pose pose = new Pose(random.nextDouble(-29e6, 29e6), 100, random.nextDouble(-29e6, 29e6),
                    random.nextDouble(-180, 180));
            Point local = new Point(random.nextDouble(hull.minX(), hull.maxX()), 1.625,
                    random.nextDouble(hull.minZ(), hull.maxZ()));
            Point world = pose.world(local);
            Point restored = pose.local(world);
            assertEquals(local.x(), restored.x(), 1e-7);
            assertEquals(local.y(), restored.y(), 1e-7);
            assertEquals(local.z(), restored.z(), 1e-7);
            Box bounds = hull.transformed(pose);
            assertTrue(world.x() >= bounds.minX() && world.x() <= bounds.maxX());
            assertTrue(world.z() >= bounds.minZ() && world.z() <= bounds.maxZ());
        }
    }

    @Test void asymmetricBoundsTransformTheCentreAsWellAsTheExtent() {
        Box bounds = new Box(-1, 0, -3, 3, 1, 7).transformed(new Pose(7, 20, 1, 90));
        assertEquals(0, bounds.minX(), 1e-9);
        assertEquals(10, bounds.maxX(), 1e-9);
        assertEquals(4, bounds.maxZ(), 1e-9);
    }

    @Test void invalidGeometryAndRatesFailAtConstruction() {
        assertThrows(IllegalArgumentException.class, () -> new Pose(0, 0, Double.NaN, 0));
        assertThrows(IllegalArgumentException.class, () -> new Box(1, 0, 0, 1, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new FlightLimits(2, 1, 0, 4, 2, 1, 1));
    }
}

package dev.starship.client;

import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CrewLightTest {
    private static void assertLocal(Pose pose, double x, double y, double z) {
        var world = pose.world(new Point(x, y, z));
        var local = CrewLight.localProbe(pose, new Vec3(world.x(), world.y(), world.z()));
        assertEquals(x, local.x(), 1e-9);
        assertEquals(y, local.y(), 1e-9);
        assertEquals(z, local.z(), 1e-9);
    }

    @Test void negativeCoordinatesStayOnTheSameSideOfCellBoundaries() {
        var origin = new Pose(0, 0, 0, 0);
        assertLocal(origin, -.5, 1.62, -.001);
        assertLocal(origin, -.501, 1.27, -1.001);
        assertLocal(origin, .5, .99, 0);
        assertLocal(origin, -1.501, -.001, 1);
    }

    @Test void headingAndFlightPositionDoNotChangeTheRoom() {
        for (double yaw : new double[]{-179.99, -90, -33.25, 0, 90, 180, 355.8}) {
            var pose = new Pose(-123456.75, 328, 73892.15, yaw);
            assertLocal(pose, 14.03, 13.62, -.65);
            assertLocal(pose, -2.01, 1.27, -11.52);
        }
    }

    @Test void liftAndJumpUseTheNewProbeImmediately() {
        var deck = new Pose(-9, -52, 7.5, 27);
        assertLocal(deck, 14, 8.62, -.65);
        assertLocal(deck, 14, 13.62, -.65);
        var destination = new Pose(18000, 360, -8000, -144);
        assertLocal(destination, 9.1, 20.62, 1.93);
    }
}

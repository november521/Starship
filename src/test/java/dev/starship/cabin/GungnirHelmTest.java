package dev.starship.cabin;

import dev.starship.core.controls.Keys;
import dev.starship.core.design.GungnirSpec;
import dev.starship.core.geometry.Pose;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GungnirHelmTest {
    private final GungnirHelm helm = new GungnirHelm();
    private final Pose origin = new Pose(0, 80, 0, 0);

    @Test void drivesAlongActualBowAndBrakesAllAxes() {
        for (double yaw : new double[]{0, 90, -117, 179.99}) {
            helm.stop();
            var start = new Pose(4, 5, 6, yaw);
            var pose = start;
            for (int t = 0; t < 80; t++) {
                helm.input(t, Keys.FORWARD | Keys.UP);
                var next = helm.advance(t, pose);
                var delta = pose.local(new dev.starship.core.geometry.Point(next.x(), next.y(), next.z()));
                assertTrue(delta.x() < 0 && -delta.x() <= GungnirSpec.INSTANCE.limits().forward() / 20 + 1e-7);
                assertEquals(0, delta.z(), 1e-7);
                assertTrue(next.y() > pose.y());
                pose = next;
            }
            helm.input(80, Keys.BRAKE | Keys.FORWARD | Keys.LEFT);
            assertEquals(pose, helm.advance(80, pose));
            assertFalse(helm.moving());
        }
    }

    @Test void staleAndRejectedCommandsCannotMoveTheShip() {
        helm.input(1, Keys.RIGHT | Keys.DOWN | Keys.BACK);
        var first = helm.advance(1, origin);
        assertTrue(first.x() > 0 && first.y() < origin.y() && first.yaw() > 0);
        assertEquals(first, helm.advance(1 + Keys.TIMEOUT_TICKS, first));
        assertFalse(helm.moving());
        helm.input(13, Keys.BACK);
        helm.obstructed();
        for (int t = 14; t < 100; t++) {
            helm.input(t, Keys.BACK);
            assertEquals(first, helm.advance(t, first));
        }
        helm.input(100, Keys.LEFT);
        assertTrue(helm.advance(100, first).yaw() < first.yaw());
        helm.stop();
        assertEquals(origin, helm.advance(101, origin));
    }
}

package dev.starship.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.space.cabin.RoofProfile;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GungnirRoofTest {
    @Test void all60016ColumnsMatchAnIndependentVerticalSkinQuery() {
        var roof = GungnirSkin.ROOF;
        int occupied = 0;
        double[] highest = new double[1];
        for (int x = -252; x < 232; x++) for (int z = -64; z < 60; z++) {
            double px = (x + .5) / 4, pz = (z + .5) / 4;
            highest[0] = Double.NEGATIVE_INFINITY;
            GungnirSkin.query(new Box(px - .01, -4, pz - .01, px + .01, 27, pz + .01),
                    box -> highest[0] = Math.max(highest[0], box.maxY()));
            assertEquals(highest[0], roof.height(px, pz));
            if (Double.isFinite(highest[0])) occupied++;
        }
        assertEquals(35308, occupied);
        assertEquals(Double.NEGATIVE_INFINITY, roof.height(-61, 13));
        assertEquals(Double.NEGATIVE_INFINITY, roof.height(57, 14));
        assertEquals(23.5, roof.height(9.1, 1.93));
        assertEquals(17.75, roof.height(19.5, -.5));
    }

    @Test void allDecksHaveCoverAfterTranslationRotationAndYawWrap() {
        var rot = new RoofProfile.Rotation();
        for (float angle : new float[]{0, 22.5f, 45, 90, 179.99f, -179.99f, -90, 0}) {
            var pose = new Pose(18352000.125, -52.781, -22512030.875, angle);
            int[] columns = new int[4];
            var decks = dev.starship.core.design.GungnirSpec.INSTANCE.decks();
            for (int d = 0; d < decks.size(); d++) {
                var area = decks.get(d).walkingArea();
                var min = GungnirDeck.local(new Point(area.minX(), area.minY(), area.maxZ()));
                var max = GungnirDeck.local(new Point(area.maxX(), area.maxY(), area.minZ()));
                for (int ix = (int) Math.floor(min.x() * 4); ix < max.x() * 4; ix++)
                    for (int iz = (int) Math.floor(min.z() * 4); iz < max.z() * 4; iz++) {
                        double x = (ix + .5) * .25, z = (iz + .5) * .25;
                        var at = pose.world(new Point(x, min.y(), z));
                        double local = rot.sample(GungnirSkin.ROOF, angle, at.x() - pose.x(), at.z() - pose.z(), 0, 0);
                        assertEquals(GungnirSkin.ROOF.height(x, z), local);
                        assertTrue(local >= max.y());
                        assertTrue(rot.sample(GungnirSkin.ROOF, angle, at.x() - pose.x(), at.z() - pose.z(), .3, -.4) >= local);
                        columns[d]++;
                    }
            }
            assertArrayEquals(new int[]{672, 6188, 6732, 1012}, columns);
        }
    }
}

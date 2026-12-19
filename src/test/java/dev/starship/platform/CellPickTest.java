package dev.starship.platform;

import dev.starship.core.design.GungnirSpec;
import dev.starship.core.geometry.Cell;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CellPickTest {
    private static final double FLOOR = GungnirSpec.INSTANCE.deck().floor();
    private final ShipSpace space = new ShipSpace(GungnirSpec.INSTANCE);

    @Test void flooringAndStackedFacesUseDeckOffsets() {
        for (int i = 0; i < 4; i++) {
            var deck = GungnirSpec.INSTANCE.decks().get(i);
            double z = deck.buildArea().maxZ() - .5;
            int row = (int) (deck.floor() - FLOOR);
            var base = new Cell(1, row, (int) Math.floor(z));
            var foot = new Vec3(1, deck.floor(), z);
            var eye = foot.add(0, 1.62, 0);
            var end = foot.add(0, -.8, 0);
            assertEquals(base, space.pick(i, eye, end, Set.of(), true).orElseThrow());
            assertTrue(space.pick(i, eye, end, Set.of(), false).isEmpty());
            assertEquals(base, space.pick(i, eye, end, Set.of(base), false).orElseThrow());
            assertEquals(new Cell(1, row + 1, base.z()),
                    space.pick(i, eye, end, Set.of(base), true).orElseThrow());
        }
    }

    @Test void fullStorageOnlyQueriesCellsAlongTheRay() {
        var all = new HashSet<Cell>();
        for (int x = -3; x <= 3; x++) {
            for (int y = -19; y <= 1; y++) {
                for (int z = -34; z < 10; z++) {
                    var cell = new Cell(x, y, z);
                    if (GungnirSpec.INSTANCE.accepts(cell)) all.add(cell);
                }
            }
        }
        assertEquals(410, all.size());
        var rand = new Random(418);
        for (int i = 0; i < 4; i++) {
            var deck = GungnirSpec.INSTANCE.decks().get(i);
            for (int j = 0; j < 180; j++) {
                var start = new Vec3(rand.nextDouble(-.16, .16), deck.floor() + 1.62, rand.nextDouble(
                        deck.buildArea().minZ() + .26, deck.buildArea().maxZ() - .26));
                // Keep the whole test ray within a fixture-free storage bay.
                var end = new Vec3(rand.nextDouble(-3.43, 3.43), deck.floor() + rand.nextDouble(.1, 1.96),
                        Math.max(deck.buildArea().minZ() + .031, Math.min(deck.buildArea().maxZ() - .031,
                                start.z + rand.nextDouble(-2.8, 2.8))));
                Cell expected = null;
                double nearest = Double.MAX_VALUE;
                for (var c : all) {
                    var b = c.bounds(FLOOR);
                    var box = new AABB(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ());
                    var hit = AABB.clip(List.of(box), start, end, BlockPos.ZERO);
                    if (hit != null && hit.getLocation().distanceToSqr(start) < nearest) {
                        expected = c;
                        nearest = hit.getLocation().distanceToSqr(start);
                    }
                }
                assertEquals(expected, space.pick(i, start, end, all, false).orElse(null));
            }
        }
    }

    @Test void aWallStopsTheRayAndOtherLevelsCannotBeHit() {
        var p = new Vec3(2.5, 3.12, -18);
        var q = new Vec3(2.5, 2, -22);
        assertTrue(space.pick(1, p, q, Set.of(new Cell(3,-7,-21)), false).isEmpty());
        assertTrue(space.pick(0, p, q, Set.of(new Cell(3,-7,-21)), false).isEmpty());
        assertTrue(space.pick(-1, p, q, Set.of(), true).isEmpty());
    }
}

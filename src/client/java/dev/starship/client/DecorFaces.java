package dev.starship.client;

import dev.starship.core.geometry.Cell;
import dev.starship.ship.ShipEntity;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;

/** Render-thread cache. A changed decor snapshot invalidates all its neighbour tests. */
final class DecorFaces {
    private static final int WEST = 1, EAST = 2, DOWN = 4, UP = 8, NORTH = 16, SOUTH = 32;
    private final Map<ShipEntity, Snapshot> cache = new WeakHashMap<>();

    record Part(Cell cell, BlockState state, int covered) {}
    private record Snapshot(Map<Cell, BlockState> source, Part[] parts) {}

    Part[] parts(ShipEntity ship, Map<Cell, BlockState> blocks) {
        Snapshot saved = cache.get(ship);
        if (saved != null && saved.source() == blocks) return saved.parts();
        Part[] parts = new Part[blocks.size()];
        Predicate<Cell> solid = cell -> {
            var state = blocks.get(cell);
            return state != null && state.isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        };
        int i = 0;
        for (var entry : blocks.entrySet()) {
            Cell c = entry.getKey();
            int covered = solid.test(c) ? neighbours(c, solid) : 0;
            parts[i++] = new Part(c, entry.getValue(), covered);
        }
        cache.put(ship, new Snapshot(blocks, parts));
        return parts;
    }

    static int neighbours(Cell cell, Predicate<Cell> solid) {
        int x = cell.x(), y = cell.y(), z = cell.z();
        return (solid.test(new Cell(x - 1, y, z)) ? WEST : 0)
                | (solid.test(new Cell(x + 1, y, z)) ? EAST : 0)
                | (solid.test(new Cell(x, y - 1, z)) ? DOWN : 0)
                | (solid.test(new Cell(x, y + 1, z)) ? UP : 0)
                | (solid.test(new Cell(x, y, z - 1)) ? NORTH : 0)
                | (solid.test(new Cell(x, y, z + 1)) ? SOUTH : 0);
    }

    /** Eye relative to the cube centre. Keep the near plane and grazing rays conservative. */
    static boolean visible(int covered, double x, double y, double z) {
        if (covered == 0 || (Math.abs(x) < 1.6 && Math.abs(y) < 1.6 && Math.abs(z) < 1.6)) return true;
        return (x < -.49 && (covered & WEST) == 0) || (x > .49 && (covered & EAST) == 0)
                || (y < -.49 && (covered & DOWN) == 0) || (y > .49 && (covered & UP) == 0)
                || (z < -.49 && (covered & NORTH) == 0) || (z > .49 && (covered & SOUTH) == 0);
    }
}

package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Pose;
import net.minecraft.world.level.block.Blocks;

public final class DockChecks {
    private DockChecks() {}

    public static void move(CabinEntity ship, Pose start, int ticks) {
        ship.moveCabin(new Pose(start.x() + .012 * ticks, start.y(), start.z() + .01 * ticks, start.yaw() + .15 * ticks));
    }

    public static void obstruct(CabinEntity ship, boolean blocked) {
        var room = ship.workshop();
        var size = ship.plan().size;
        if (room == null) throw new IllegalStateException("missing workshop");
        for (int j = 0; j < 2; j++) {
            var pos = room.pos(new Cell(0, j, size.minZ()));
            if (!room.level.setBlockAndUpdate(pos, (blocked ? Blocks.IRON_BLOCK : Blocks.AIR).defaultBlockState()))
                throw new IllegalStateException("failed fixture placement");
        }
    }
}

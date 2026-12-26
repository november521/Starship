package dev.starship.smoke;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;

/** Survival landing fixture. Wait for the normal player tickets, never load a route column. */
final class DropPool {
    private static boolean placed;

    static void prepare(ServerPlayer p) {
        if (placed) return;
        var level = p.serverLevel();
        int x = p.getBlockX(), z = p.getBlockZ();
        for (int i : new int[] {-4, 4}) for (int j : new int[] {-4, 4}) {
            if (level.getChunkSource().getChunkNow((x + i) >> 4, (z + j) >> 4) == null) return;
        }
        int y = Math.max(64, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) + 2);
        if (p.getY() - y < 18) throw new IllegalStateException("Drop pool late " + p.position() + " surface=" + y);
        for (int dy = -6; dy <= 0; dy++) {
            for (int i = -4; i <= 4; i++) for (int j = -4; j <= 4; j++) {
                var block = dy == -6 || Math.max(Math.abs(i), Math.abs(j)) == 4 ? Blocks.STONE : Blocks.WATER;
                level.setBlock(new BlockPos(x + i, y + dy, z + j), block.defaultBlockState(), 2);
            }
        }
        placed = true;
        System.out.println("Survival landing pool " + x + "," + y + "," + z + " player=" + p.position());
    }

    private DropPool() {}
}

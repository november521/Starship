package dev.starship.cabin;

import dev.starship.space.cabin.Deck;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** Import only the seven known Alpha.8 blocks, once, with their inventory components intact. */
final class LegacyRig {
    private LegacyRig() {}

    static Workshop importRoom(CabinEntity ship, CabinLayout layout) {
        var level = (ServerLevel) ship.level();
        var source = level.getServer().getLevel(Workshop.KEY);
        if (source == null) return null;
        ChunkPos origin = RoomIndex.get(source).legacy(ship.getUUID());
        if (origin == null) return null;
        source.getChunk(origin.x, origin.z);
        var machines = new CompoundTag();
        for (int i = 0; i < Workshop.RIG.size(); ++i) {
            var c = Workshop.RIG.get(i);
            var p = position(origin, i);
            var state = source.getBlockState(p);
            if (!state.is(Workshop.INITIAL.get(i).getBlock()) || layout.view.containsKey(c)) return null;
            if (state.hasBlockEntity()) {
                var be = source.getBlockEntity(p);
                if (be == null) return null;
                machines.put(Integer.toString(Deck.index(c)), be.saveWithFullMetadata(source.registryAccess()));
            }
        }
        var data = new CompoundTag();
        data.putInt("Format", 1);
        data.putInt("Slot", RoomIndex.get(level).allocate(ship.getUUID()));
        data.putUUID("Owner", ship.getUUID());
        data.put("Machines", machines);
        for (int i = 0; i < Workshop.RIG.size(); i++)
            layout.put(Workshop.RIG.get(i), source.getBlockState(position(origin, i)));
        Workshop room = null;
        try {
            room = Workshop.open(ship, data);
        } finally {
            if (room == null) Workshop.RIG.forEach(c -> layout.put(c, Blocks.AIR.defaultBlockState()));
        }
        return room;
    }

    /** A successful read of the new snapshot is the commit point. Never erase the only durable copy. */
    static boolean retire(CabinEntity ship) {
        var source = ((ServerLevel) ship.level()).getServer().getLevel(Workshop.KEY);
        if (source == null) return false;
        ChunkPos origin = RoomIndex.get(source).legacy(ship.getUUID());
        if (origin == null) return false;
        source.getChunk(origin.x, origin.z);
        for (int i = 0; i < Workshop.RIG.size(); i++) {
            var state = source.getBlockState(position(origin, i));
            if (!state.isAir() && !state.is(Workshop.INITIAL.get(i).getBlock())) return false;
        }
        // This dimension has no active room tickets. Do not trigger drops or neighbour updates.
        for (int i = Workshop.RIG.size() - 1; i >= 0; --i) {
            var pos = position(origin, i);
            if (source.getBlockState(pos).isAir()) continue;
            source.removeBlockEntity(pos);
            source.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS);
        }
        return true;
    }

    private static BlockPos position(ChunkPos chunk, int index) {
        var c = Workshop.RIG.get(index);
        return chunk.getBlockAt(8 + c.x(), 64 + c.y(), 8 + c.z());
    }
}

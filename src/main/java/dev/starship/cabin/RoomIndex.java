package dev.starship.cabin;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;

/** Append-only. Cloning an entity with a new UUID cannot claim the old inventory. */
final class RoomIndex extends SavedData {
    private final Map<UUID, Integer> rooms = new HashMap<>();

    static RoomIndex get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new Factory<>(RoomIndex::new, RoomIndex::read), "starship_rooms");
    }

    private static RoomIndex read(CompoundTag data, HolderLookup.Provider registry) {
        RoomIndex index = new RoomIndex();
        for (String key : data.getAllKeys()) {
            int slot = data.getInt(key);
            if (slot < 0 || slot >= data.size()) throw new IllegalStateException("Invalid room index");
            index.rooms.put(UUID.fromString(key), slot);
        }
        if (index.rooms.values().stream().distinct().count() != index.rooms.size())
            throw new IllegalStateException("Duplicate room index");
        return index;
    }

    @Override public CompoundTag save(CompoundTag data, HolderLookup.Provider registry) {
        rooms.forEach((id, slot) -> data.putInt(id.toString(), slot));
        return data;
    }

    ChunkPos find(UUID owner, boolean create) {
        Integer slot = rooms.get(owner);
        if (slot == null) {
            if (!create || rooms.size() >= 1_000_000) return null;
            slot = rooms.size();
            rooms.put(owner, slot);
            setDirty();
        }
        // A radius-two region ticket must not keep a neighbouring rig ticking.
        return new ChunkPos(32 + (slot % 1000) * 8, 32 + (slot / 1000) * 8);
    }
}

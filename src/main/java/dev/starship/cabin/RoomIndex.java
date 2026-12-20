package dev.starship.cabin;

import dev.starship.space.cabin.CabinAddress;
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

    int allocate(UUID owner) {
        Integer slot = rooms.get(owner);
        if (slot == null) {
            if (rooms.size() >= CabinAddress.CAPACITY) return -1;
            slot = rooms.size();
            rooms.put(owner, slot);
            setDirty();
        }
        return slot;
    }

    /** Alpha.8 only. Never allocate a new vanilla workshop ticket for an unrecognized UUID. */
    ChunkPos legacy(UUID owner) {
        Integer slot = rooms.get(owner);
        if (slot == null) return null;
        return new ChunkPos(32 + (slot % 1000) * 8, 32 + (slot / 1000) * 8);
    }
}

package dev.starship.storage;

import dev.starship.core.design.ShipSpec;
import dev.starship.core.geometry.Cell;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Format 1: canonical decimal packed BlockPos -> namespaced registry ID. Also used for sync protocol 1. */
public final class DecorCodec {
    public static CompoundTag encode(Map<Cell, String> blocks) {
        var tag = new CompoundTag();
        blocks.forEach((cell, id) -> tag.putString(
                Long.toString(BlockPos.asLong(cell.x(), cell.y(), cell.z())), id));
        return tag;
    }

    public static Map<Cell, String> decode(CompoundTag tag, ShipSpec spec) {
        var blocks = new HashMap<Cell, String>();
        for (String key : tag.getAllKeys()) {
            if (!tag.contains(key, Tag.TAG_STRING)) continue;
            String id = tag.getString(key);
            if (!spec.palette().contains(id)) continue;
            long packed;
            try {
                packed = Long.parseLong(key);
            } catch (NumberFormatException ignored) {
                continue;
            }
            if (!Long.toString(packed).equals(key)) continue;
            BlockPos pos = BlockPos.of(packed);
            var cell = new Cell(pos.getX(), pos.getY(), pos.getZ());
            if (spec.deck().accepts(cell)) blocks.put(cell, id);
        }
        return Map.copyOf(blocks);
    }

    private DecorCodec() {}
}

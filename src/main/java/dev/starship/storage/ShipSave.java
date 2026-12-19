package dev.starship.storage;

import com.mojang.logging.LogUtils;
import dev.starship.core.design.ShipSpec;
import dev.starship.core.geometry.Cell;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * Owns only the ship-specific fields of one entity. Never interpret a future version as an empty cabin.
 * Recognized entries can be shown, but an incomplete decode locks edits and round-trips the original tags.
 */
public final class ShipSave {
    public static final int FORMAT = 1;
    private static final String VERSION = "StarshipFormat";
    private static final String DECOR = "Decor";
    private CompoundTag preserved;

    public boolean readOnly() { return preserved != null; }

    public Map<Cell, String> read(CompoundTag source, ShipSpec spec) {
        preserved = null;
        boolean supported = !source.contains(VERSION)
                || (source.contains(VERSION, Tag.TAG_INT) && source.getInt(VERSION) == FORMAT);
        boolean validShape = !source.contains(DECOR) || source.contains(DECOR, Tag.TAG_COMPOUND);
        boolean unknownFields = source.getAllKeys().stream()
                .anyMatch(name -> name.startsWith("Starship") && !name.equals(VERSION));
        var tag = source.getCompound(DECOR);
        Map<Cell, String> result = supported && validShape ? DecorCodec.decode(tag, spec) : Map.of();
        if (!supported || !validShape || unknownFields || tag.size() != result.size()) {
            preserved = new CompoundTag();
            for (var key : source.getAllKeys()) {
                if (key.equals(DECOR) || key.startsWith("Starship")) {
                    preserved.put(key, source.get(key).copy());
                }
            }
            LogUtils.getLogger().warn("Ship data not fully understood. Preserving fields and disabling decoration edits.");
        }
        return result;
    }

    public void write(CompoundTag target, Map<Cell, String> blocks) {
        if (preserved != null) {
            // A recursive merge could leave stale cells in Decor when the destination is reused.
            for (var key : preserved.getAllKeys()) target.put(key, preserved.get(key).copy());
            return;
        }
        target.putInt(VERSION, FORMAT);
        target.put(DECOR, DecorCodec.encode(blocks));
    }
}

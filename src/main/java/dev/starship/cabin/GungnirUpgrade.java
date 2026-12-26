package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.space.cabin.SpaceSize;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Alpha.22 anchored at D3. Preserve world positions and remap only the backing addresses. */
final class GungnirUpgrade {
    private static final SpaceSize OLD = new SpaceSize(31, 32, 4);

    static CompoundTag upgrade(CompoundTag original) {
        if (original.getBoolean("D4Origin")) return original;
        var tag = original.copy();
        tag.putBoolean("D4Origin", true);
        reindex(tag, "Decor");
        for (var key : new String[]{"Loose", "Residents"}) {
            var positions = tag.getCompound(key);
            for (String id : positions.getAllKeys()) {
                var p = positions.getCompound(id);
                p.putDouble("y", p.getDouble("y") + GungnirDeck.D3);
            }
        }
        var workshop = tag.getCompound("Workshop");
        if (!workshop.isEmpty()) {
            reindex(workshop, "Machines");
            // Old cargo used the middle Z column and X columns 0 and +1.
            // The new five-column row spans X -2..+2. Tick X/Z are absolute.
            var ticks = workshop.getCompound("Ticks");
            var pages = new CompoundTag();
            for (int i = 0; i < 5; i++) pages.put(Integer.toString(i), new CompoundTag());
            for (int i = 0; i < 9; i++) {
                var old = ticks.getCompound(Integer.toString(i));
                for (var name : new String[]{"BlockTicks", "FluidTicks"}) {
                    var list = old.getList(name, Tag.TAG_COMPOUND);
                    for (int j = 0; j < list.size(); j++) {
                        var tick = list.getCompound(j);
                        tick.putInt("y", tick.getInt("y") + GungnirDeck.D3);
                    }
                }
                if (i >= 3 && i < 6) pages.put(Integer.toString(i - 2), old);
            }
            workshop.put("Ticks", pages);
        }
        return tag;
    }

    private static void reindex(CompoundTag parent, String key) {
        var source = parent.getCompound(key);
        var mapped = new CompoundTag();
        for (String index : source.getAllKeys()) {
            // Unknown keys must reach the existing read-only fallback instead of losing the entity.
            String target = "legacy_" + index;
            try {
                int i = Integer.parseInt(index);
                if (i >= 0 && i < OLD.volume() && Integer.toString(i).equals(index)) {
                    var old = OLD.cell(i);
                    var cell = new Cell(old.x(), old.y() + GungnirDeck.D3, old.z());
                    if (GungnirDeck.SIZE.contains(cell)) target = Integer.toString(GungnirDeck.SIZE.index(cell));
                }
            } catch (NumberFormatException ignored) {
                // Retain the original key and data under the legacy prefix.
            }
            mapped.put(target, source.get(index));
        }
        parent.put(key, mapped);
    }

    private GungnirUpgrade() {}
}

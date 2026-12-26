package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GungnirUpgradeTest {
    @Test void rebaseD3OnlyOnceAndPreserveOriginalSave() {
        var source = new CompoundTag();
        var station = new CompoundTag();
        station.putString("513", "cargo");
        source.put("Decor", station);
        var workshop = new CompoundTag();
        source.put("Workshop", workshop);
        workshop.put("Machines", station.copy());
        var ticks = new CompoundTag();
        workshop.put("Ticks", ticks);
        for (int i = 0; i < 9; i++) ticks.put(Integer.toString(i), new CompoundTag());
        var tick = new CompoundTag();
        tick.putInt("y", 64);
        var list = new ListTag();
        list.add(tick);
        ticks.getCompound("4").put("FluidTicks", list);
        var occupants = new CompoundTag();
        var point = new CompoundTag();
        point.putDouble("y", .125);
        occupants.put("entity", point);
        source.put("Loose", occupants);
        source.put("Residents", occupants.copy());

        var result = GungnirUpgrade.upgrade(source);
        assertTrue(result.getBoolean("D4Origin"));
        assertEquals(result, GungnirUpgrade.upgrade(result));
        assertFalse(source.contains("D4Origin"));
        assertEquals(64, tick.getInt("y"));
        var index = Integer.toString(GungnirDeck.SIZE.index(new Cell(2, 7, 0)));
        assertEquals("cargo", result.getCompound("Decor").getString(index));
        var room = result.getCompound("Workshop");
        assertEquals("cargo", room.getCompound("Machines").getString(index));
        assertEquals(5, room.getCompound("Ticks").size());
        assertEquals(71, room.getCompound("Ticks").getCompound("2")
                .getList("FluidTicks", Tag.TAG_COMPOUND).getCompound(0).getInt("y"));
        for (String key : new String[]{"Loose", "Residents"})
            assertEquals(7.125, result.getCompound(key).getCompound("entity").getDouble("y"));
    }

    @Test void badKeyIsRetainedForTheReadOnlyFallback() {
        var source = new CompoundTag();
        var decor = new CompoundTag();
        decor.putString("future", "unknown data");
        source.put("Decor", decor);
        assertEquals("unknown data", GungnirUpgrade.upgrade(source).getCompound("Decor").getString("legacy_future"));
    }
}

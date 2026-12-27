package dev.starship.cabin;

import dev.starship.Starship;
import dev.starship.core.geometry.Cell;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

/** Real block registries, but no spawned entities, world edits or reserved room columns. */
public final class CabinSaveChecks {
    private static final UUID OWNER = new UUID(5, 8);

    private CabinSaveChecks() {}

    public static void verify(ServerLevel level) {
        // Alpha.22 D3 (2,0,0) moved to (2,7,0). Daylight (2,0,-9) never moved.
        roundTrip(level, 4, "513", "5211", new Cell(2, 7, 0), 93);
        roundTrip(level, 5, "42", "42", new Cell(2, 0, -9), 100);

        var future = sample(255, "unknown");
        var ship = Starship.CABIN.get().create(level);
        ship.readAdditionalSaveData(future);
        var saved = new CompoundTag();
        ship.addAdditionalSaveData(saved);
        check(saved.getInt("SpacePlan") == 255 && saved.getCompound("Decor").equals(future.getCompound("Decor"))
                && saved.getCompound("Workshop").equals(future.getCompound("Workshop")), "unknown layout was overwritten");
    }

    private static CompoundTag sample(int plan, String address) {
        var data = new CompoundTag();
        data.putInt("SpacePlan", plan);
        data.putInt("Transfers", 11);
        data.putUUID("DockOwner", OWNER);
        var block = new CompoundTag();
        block.putString("Name", "minecraft:gold_block");
        var decor = new CompoundTag();
        decor.put(address, block);
        data.put("Decor", decor);
        var workshop = new CompoundTag();
        workshop.putLong("Fixture", 1234L);
        data.put("Workshop", workshop);
        return data;
    }

    private static void roundTrip(ServerLevel level, int plan, String oldKey, String newKey, Cell cell, double height) {
        var data = sample(plan, oldKey);
        double y = 100;
        for (int pass = 0; pass < 2; pass++) {
            var copy = Starship.CABIN.get().create(level);
            copy.setPos(0, y, 0);
            copy.readAdditionalSaveData(data);
            check(copy.getY() == height && copy.plan().id == plan && copy.epoch() == 11, "wrong origin or identity");
            check(copy.blocks().size() == 1 && copy.blocks().get(cell) == Blocks.GOLD_BLOCK.defaultBlockState(),
                    "cargo address changed");
            var saved = new CompoundTag();
            copy.addAdditionalSaveData(saved);
            check(saved.getInt("SpacePlan") == plan && saved.getUUID("DockOwner").equals(OWNER)
                    && saved.getBoolean("D4Origin") == (plan == 4)
                    && saved.getCompound("Decor").contains(newKey)
                    && saved.getCompound("Workshop").getLong("Fixture") == 1234L, "incomplete cabin save");
            if (pass == 1) check(saved.equals(data), "second save changed the upgraded layout");
            data = saved;
            y = copy.getY();
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}

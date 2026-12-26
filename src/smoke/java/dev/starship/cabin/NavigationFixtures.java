package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/** Writes only the test player's isolated log, exercising the real serialization. */
public final class NavigationFixtures {
    public static void foreignPoint(ServerPlayer who) {
        Waypoint.save(who, List.of(new Waypoint(UUID.randomUUID(), "Nether", Level.NETHER.location(), 512, 64, 512)));
    }

    private static final Cell CHEST = new Cell(-2, 0, -6);
    private static final Cell FURNACE = new Cell(2, 0, -6);

    /** The actual ship inventory and furnace, backed by the moving-space block entities. */
    public static void load(ServerPlayer who) {
        var ship = CabinEntity.current(who);
        var level = who.serverLevel();
        level.setBlockAndUpdate(ship.storage(CHEST), Blocks.CHEST.defaultBlockState());
        level.setBlockAndUpdate(ship.storage(FURNACE), Blocks.FURNACE.defaultBlockState());
        var chest = (Container) level.getBlockEntity(ship.storage(CHEST));
        for (int slot = 0; slot < 13; slot++) {
            var stack = new ItemStack(Items.DIAMOND, 1 + slot);
            stack.set(DataComponents.CUSTOM_NAME, Component.literal("Cargo-" + slot));
            chest.setItem(slot, stack);
        }
        var smelter = (Container) level.getBlockEntity(ship.storage(FURNACE));
        smelter.setItem(0, new ItemStack(Items.RAW_IRON, 8));
        smelter.setItem(1, new ItemStack(Items.COAL));
        smelter.setChanged();
        chest.setChanged();
    }

    public static void audit(ServerPlayer who, boolean done) {
        var ship = CabinEntity.current(who);
        var chest = (Container) who.serverLevel().getBlockEntity(ship.storage(CHEST));
        for (int slot = 0; slot < 27; slot++) {
            var item = chest.getItem(slot);
            if (slot < 13 ? !item.is(Items.DIAMOND) || item.getCount() != slot + 1
                    || !item.getHoverName().getString().equals("Cargo-" + slot) : !item.isEmpty())
                throw new IllegalStateException("Cargo mismatch in slot " + slot + ": " + item);
        }
        var furnace = (Container) who.serverLevel().getBlockEntity(ship.storage(FURNACE));
        int iron = furnace.countItem(Items.IRON_INGOT);
        int ore = furnace.countItem(Items.RAW_IRON);
        if (iron + ore != 8 || done && (iron != 8 || furnace.countItem(Items.COAL) != 0))
            throw new IllegalStateException("Invalid processing state " + iron + "/" + ore);
        System.out.println("G5 manifest 91 named diamonds, ingots=" + iron + " ore=" + ore + " transfers=" + ship.epoch());
    }

    private NavigationFixtures() {}
}

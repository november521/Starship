package dev.starship.cabin;

import dev.starship.cabin.mixin.FurnaceAccess;
import dev.starship.core.geometry.Cell;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.FurnaceMenu;
import net.minecraft.world.inventory.HopperMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;

/** Adapt the validity test only. Slots, data, shift clicks and synchronization belong to vanilla. */
final class CabinMenus {
    static boolean open(CabinEntity cabin, Workshop room, ServerPlayer player, Cell cell) {
        var machine = room.machine(cell);
        if (machine == null) return false;
        var menu = new SimpleMenuProvider((id, inventory, viewer) -> {
            if (machine instanceof ChestBlockEntity chest) {
                return new ChestMenu(MenuType.GENERIC_9x3, id, inventory, chest, 3) {
                    @Override public boolean stillValid(Player p) {
                        return cabin.canUse(p, cell, chest);
                    }
                };
            }
            if (machine instanceof FurnaceBlockEntity furnace) {
                return new FurnaceMenu(id, inventory, furnace, ((FurnaceAccess) furnace).starship$progress()) {
                    @Override public boolean stillValid(Player p) {
                        return cabin.canUse(p, cell, furnace);
                    }
                };
            }
            if (machine instanceof HopperBlockEntity hopper) {
                return new HopperMenu(id, inventory, hopper) {
                    @Override public boolean stillValid(Player p) {
                        return cabin.canUse(p, cell, hopper);
                    }
                };
            }
            return null;
        }, room.state(cell).getBlock().getName());
        return player.openMenu(menu).isPresent();
    }

    private CabinMenus() {}
}

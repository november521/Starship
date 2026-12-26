package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Keep the original menu, including its own permissions and slot logic. Never move a player to storage. */
public final class CabinMenus {
    public interface Owner {
        Binding starship$binding();
        void starship$bind(Binding binding);
    }

    public record Binding(AbstractContainerMenu menu, CabinEntity ship, Cell cell, Block block,
                          BlockEntity machine, int epoch) {}

    static InteractionResult interact(CabinEntity ship, ServerPlayer player, Cell cell, Supplier<InteractionResult> action) {
        var room = ship.workshop();
        var before = player.containerMenu;
        var result = CabinInteraction.scoped(ship, player, room.pos(cell), action);
        if (player.containerMenu != before && player.containerMenu != player.inventoryMenu && room.grid.size.contains(cell)) {
            var binding = new Binding(player.containerMenu, ship, cell, room.state(cell).getBlock(),
                    room.machine(cell), ship.epoch());
            ((Owner) player).starship$bind(binding);
        }
        return result;
    }

    public static boolean valid(AbstractContainerMenu menu, Player viewer, BooleanSupplier original) {
        if (!(viewer instanceof Owner owner) || !(viewer instanceof ServerPlayer player)) return original.getAsBoolean();
        var binding = owner.starship$binding();
        if (binding == null || binding.menu != menu) return original.getAsBoolean();
        return player.containerMenu == menu && binding.ship.canUse(player, binding)
                && CabinInteraction.scoped(binding.ship, player, null, original::getAsBoolean);
    }

    private CabinMenus() {}
}

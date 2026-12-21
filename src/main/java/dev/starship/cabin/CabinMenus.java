package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Keep the original menu, including its own permissions and slot logic. Never move a player to storage. */
public final class CabinMenus {
    public interface Owner {
        Binding starship$binding();
        void starship$bind(Binding binding);
    }

    public record Binding(AbstractContainerMenu menu, CabinEntity ship, Cell cell, Block block,
                          BlockEntity machine, int epoch) {}

    private record Scope(ServerPlayer player, CabinGrid grid, Vec3 eye) {}
    private static final ThreadLocal<Scope> CURRENT = new ThreadLocal<>();

    static void interact(CabinEntity ship, ServerPlayer player, Cell cell, Runnable action) {
        var room = ship.workshop();
        var before = player.containerMenu;
        scoped(ship, player, () -> {
            action.run();
            return true;
        });
        if (player.containerMenu != before && player.containerMenu != player.inventoryMenu) {
            var binding = new Binding(player.containerMenu, ship, cell, room.state(cell).getBlock(),
                    room.machine(cell), ship.epoch());
            ((Owner) player).starship$bind(binding);
        }
    }

    public static boolean valid(AbstractContainerMenu menu, Player viewer, BooleanSupplier original) {
        if (!(viewer instanceof Owner owner) || !(viewer instanceof ServerPlayer player)) return original.getAsBoolean();
        var binding = owner.starship$binding();
        if (binding == null || binding.menu != menu) return original.getAsBoolean();
        return player.containerMenu == menu && binding.ship.canUse(player, binding)
                && scoped(binding.ship, player, original);
    }

    static boolean scoped(CabinEntity ship, ServerPlayer player, BooleanSupplier action) {
        var previous = CURRENT.get();
        var grid = ship.workshop().grid;
        var eye = grid.absolute(ship.feet(player)).add(0, player.getEyeHeight(), 0);
        CURRENT.set(new Scope(player, grid, eye));
        try {
            return action.getAsBoolean();
        } finally {
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
    }

    /** Only a validated interaction may project its own storage address through the real border. */
    public static boolean withinBorder(net.minecraft.world.level.border.WorldBorder border, BlockPos pos) {
        var scope = CURRENT.get();
        if (scope == null || scope.grid.getLevel().getWorldBorder() != border
                || !scope.grid.ticking(pos) && !CabinBuckets.support(scope.player, scope.grid, pos))
            return false;
        var world = scope.grid.world(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5);
        return border.isWithinBounds(world.x(), world.z());
    }

    /** HUDs can ask about a real local hit. The server requires an already validated interaction. */
    public static boolean reachable(Player player, BlockPos pos, double padding) {
        double range = player.blockInteractionRange() + padding;
        if (player.level().isClientSide) {
            var column = CabinColumns.of(player.level()).at(pos);
            return column != null && column.clientReach(player, pos, range);
        }
        var context = CURRENT.get();
        if (context == null || context.player != player || !context.grid.ticking(pos)) return false;
        return new AABB(pos).distanceToSqr(context.eye) < range * range;
    }

    private CabinMenus() {}
}

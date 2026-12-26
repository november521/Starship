package dev.starship.platform;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerPlayer;

/** Prototype policy shared by commands, incoming packets and pilot permission changes. */
public final class ShipAccess {
    private static final int LEVEL = 2;

    public static boolean commands(CommandSourceStack source) {
        return source.hasPermission(LEVEL);
    }

    /** The key is transferable. Only the server grants a seat and checks it again every tick. */
    public static boolean hasFlightKey(Player player) {
        return player.getInventory().contains(stack -> stack.getItem() instanceof FlightKey);
    }

    /** Legacy G0 test spaces retain their operator-only controls. */
    public static boolean aboard(ServerPlayer player) {
        return player.hasPermissions(LEVEL) && passenger(player);
    }

    public static boolean passenger(ServerPlayer player) {
        return player.isAlive() && (player.isCreative() || player.gameMode.getGameModeForPlayer() == net.minecraft.world.level.GameType.SURVIVAL);
    }

    public static boolean operate(ServerPlayer player) {
        return player.isAlive() && player.isCreative() && player.hasPermissions(LEVEL);
    }

    private ShipAccess() {}
}
